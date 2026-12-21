param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$DefenseId = '4ba013f9-8426-4ff6-b3de-579cc0a3a7f2',
    [int]$ExpectedVersion = 7
)
$ErrorActionPreference='Stop'
$projectUrl="$BaseUrl/api/v1/defenses/$DefenseId/conclusion-project"
$jobsUrl="$projectUrl/semantic-jobs"
$project=Invoke-RestMethod $projectUrl
if ($project.version -ne $ExpectedVersion) { throw 'Saved project version has changed. Inspect the new version before requesting generation.' }
$model=Invoke-RestMethod "$jobsUrl/model"
if (-not $model.available) { throw $model.message }
$output=Join-Path $PSScriptRoot ("..\outputs\tyurenkov-resumed-"+(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,6))
New-Item -ItemType Directory -Path $output -Force | Out-Null
$jobs=@()
foreach ($section in @('personalContribution','opponents','reviews')) {
    $body=@{requestKey=[guid]::NewGuid();sectionId=$section;expectedVersion=$ExpectedVersion;
        actor='Технический прогон';reason='Повторная генерация после исправления границ цитат и разделения отзывов; подтверждения секретаря не выставляются.'} | ConvertTo-Json
    $jobs+=Invoke-RestMethod $jobsUrl -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body))
}
$jobs | ConvertTo-Json -Depth 20 | Set-Content (Join-Path $output 'jobs-started.json') -Encoding utf8
$deadline=[DateTimeOffset]::UtcNow.AddMinutes(29)
foreach ($job in $jobs) {
    do {
        $detail=Invoke-RestMethod "$jobsUrl/$($job.id)"
        if ($detail.job.state -notin @('QUEUED','RUNNING')) { break }
        if ([DateTimeOffset]::UtcNow -gt $deadline) { throw 'Time limit reached. Jobs remain available in the interface; no project text was applied.' }
        Start-Sleep -Seconds 2
    } while ($true)
    $detail | ConvertTo-Json -Depth 80 | Set-Content (Join-Path $output ($job.sectionId+'.json')) -Encoding utf8
    Write-Host "$($job.sectionId): $($detail.job.state)"
}
$current=Invoke-RestMethod $projectUrl
if ($current.version -ne $ExpectedVersion -or $current.snapshotId -ne $project.snapshotId -or $current.cardRevision -ne $project.cardRevision) {
    throw 'Project or card changed during generation; preview was not exported.'
}
Invoke-WebRequest "$jobsUrl/preview.docx?expectedVersion=$ExpectedVersion" -OutFile (Join-Path $output 'tyurenkov-draft-with-sources.docx')
Write-Host 'Marked draft exported. No jobs applied, no confirmations set, no council decision entered.'
Write-Host $output
