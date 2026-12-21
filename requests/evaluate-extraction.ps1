param(
    [Parameter(Mandatory = $true)][string]$Card,
    [Parameter(Mandatory = $true)][string]$Reference,
    [string]$Output = 'target/evaluation.json'
)
$ErrorActionPreference = 'Stop'
$cardData = Get-Content -LiteralPath $Card -Raw -Encoding UTF8 | ConvertFrom-Json
if ($cardData.card) { $cardData = $cardData.card }
$referenceData = Get-Content -LiteralPath $Reference -Raw -Encoding UTF8 | ConvertFrom-Json
if (!$cardData.documents -or !$referenceData.entries) { throw 'Expected documents[] and reference entries[]' }
function Normalize-Field([string]$Field, [string]$Value) {
    $valueText = [regex]::Replace($Value.Normalize([Text.NormalizationForm]::FormKC), '\s+', ' ').Trim().ToLowerInvariant()
    switch ($Field) {
        'title' { return ($valueText -replace '^на тему\s*[:：]?\s*','' -replace '^[«"]|[»"]$','').Trim() }
        'degree' { return ($valueText -replace '^кандидат[а-яё]*\s+','кандидат ' -replace '^доктор[а-яё]*\s+','доктор ') }
        'specialty' { $code = [regex]::Match($valueText,'\b[1-5]\.\d{1,2}\.\d{1,2}\b'); if ($code.Success) { return $code.Value }; return $valueText }
        default { return $valueText }
    }
}
$checks = @()
foreach ($entry in $referenceData.entries) {
    if ($entry.status -ne 'VISUALLY_VERIFIED') { continue }
    $documents = @($cardData.documents | Where-Object { $_.filename -eq $entry.filename -and $_.sha256 -eq $entry.sha256 })
    $evidence = @()
    foreach ($document in $documents) {
        if ($entry.participantRole) {
            foreach ($person in @($document.participants | Where-Object { $_.role -eq $entry.participantRole })) {
                if ($entry.participantName) {
                    $names = @($person.fields.name.values | ForEach-Object { Normalize-Field 'name' $_.value })
                    if ($names -notcontains (Normalize-Field 'name' $entry.participantName)) { continue }
                }
                $evidence += @($person.fields.($entry.field).values)
            }
        } else { $evidence += @($document.fields.($entry.field).values) }
    }
    $expected = Normalize-Field $entry.field $entry.value
    $matches = @($evidence | Where-Object { $_ -and (Normalize-Field $entry.field $_.value) -eq $expected })
    $correct = @($matches | Where-Object { $_.page -eq $entry.page }).Count -gt 0
    $checks += [ordered]@{filename=$entry.filename;field=$entry.field;participant=$entry.participantName;
        expected=$entry.value;expectedPage=$entry.page;sourceHashFound=($documents.Count -gt 0);
        correctValueWithSourceAndPage=$correct;observed=@($evidence | Where-Object { $_ } | ForEach-Object { @{value=$_.value;page=$_.page} })}
}
$checkedEvidence = 0
$invalidEvidence = @()
foreach ($document in $cardData.documents) {
    $fieldSets = @($document.fields) + @($document.participants | ForEach-Object { $_.fields }) +
        @([pscustomobject]@{structuredRemarks=[pscustomobject]@{values=@($document.remarks | ForEach-Object { $_.sources })}})
    foreach ($fields in $fieldSets) {
        foreach ($property in $fields.PSObject.Properties) {
            foreach ($evidence in $property.Value.values) {
                $checkedEvidence++
                $page = @($document.pages | Where-Object { $_.number -eq $evidence.page })
                $valid = $page.Count -eq 1 -and $evidence.start -ge 0 -and $evidence.end -ge $evidence.start
                if ($valid) { $valid = $evidence.end -le $page[0].text.Length }
                if ($valid) { $valid = $page[0].text.Substring($evidence.start,$evidence.end-$evidence.start) -ceq $evidence.quote }
                if ($valid) { $valid = $page[0].method -eq $evidence.method }
                if (!$valid) { $invalidEvidence += @{document=$document.id;field=$property.Name;page=$evidence.page} }
            }
        }
    }
}
$matched = @($checks | Where-Object { $_.correctValueWithSourceAndPage }).Count
$report = [ordered]@{scope='Development sample only; not overall precision or acceptance results';
    evaluatedReferenceEntries=$checks.Count;correctValueWithSourceAndPage=$matched;
    checkedEvidence=$checkedEvidence;invalidEvidence=$invalidEvidence;checks=$checks}
$report | ConvertTo-Json -Depth 20 | Set-Content -LiteralPath $Output -Encoding UTF8
Write-Output "Reference values with correct source/page: $matched/$($checks.Count); valid evidence: $($checkedEvidence-$invalidEvidence.Count)/$checkedEvidence"
Write-Output $Output
if ($invalidEvidence.Count -gt 0) { throw 'Evidence offsets do not reproduce the archived quotes' }
