const {test} = require('node:test');
const assert = require('node:assert/strict');
const {describe, identityField} = require('../../main/resources/static/card-presentation.js');

test('legacy cards show supervisor evidence with its actual reading status', () => {
  const input = {canonicalFields:{}, documents:[{id:'a', kind:'ABSTRACT', fields:{supervisor:{values:[
    {value:'Петров Пётр Петрович',page:1,method:'OCR_TESSERACT'}]}}}]};
  const before = JSON.stringify(input);
  assert.equal(identityField('supervisor', input).suggestedValue, 'Петров Пётр Петрович');
  assert.equal(describe('identity.supervisor', input).code, 'SCAN');
  assert.equal(JSON.stringify(input), before);
});

test('legacy workplace variants include the organization conclusion and preserve conflicts', () => {
  const input = {documents:[{id:'a',kind:'ABSTRACT',fields:{workplace:{values:[{value:'Университет А',page:1,method:'PDF_TEXT'}]}}},
    {id:'b',kind:'ORGANIZATION_CONCLUSION',fields:{workplace:{values:[{value:'Университет Б',page:1,method:'PDF_TEXT'}]}}},
    {id:'c',kind:'OPPONENT_REVIEW',fields:{workplace:{values:[{value:'Организация оппонента',page:1,method:'PDF_TEXT'}]}}}]};
  assert.equal(identityField('workplace', input).candidates.length, 2);
  assert.equal(identityField('workplace', input).suggestedValue, '');
  assert.equal(describe('identity.workplace', input).code, 'CONFLICT');
});
test('review details use only the selected document evidence', () => {
  const input={documents:[{id:'r1',fields:{reviewAuthor:{values:[{value:'И.И. Иванов',page:1,method:'PDF_TEXT'}]}}},
    {id:'r2',fields:{reviewAuthor:{values:[{value:'П.П. Петров',page:1,method:'OCR_TESSERACT'}]}}}]};
  assert.equal(describe('review.r1.reviewAuthor',input).code,'SOURCE');
  assert.equal(describe('review.r2.reviewAuthor',input).code,'SCAN');
  assert.equal(describe('review.r1.reviewDate',input).code,'MISSING');
});
function card(values = ['Тема', 'ТЕМА'], method = 'PDF_TEXT') {
  return {documents: values.map((value, i) => ({id:`doc-${i}`,sha256:`hash-${i}`,pages:[{number:1,issue:''}],
    fields:{title:{values:[{value,page:1,method}]}}})), canonicalFields:{title:{status:'REQUIRES_REVIEW',
    candidates:values.map((value,i)=>({documentId:`doc-${i}`,field:'title',evidenceIndex:0,value,normalized:'same'}))}}};
}
test('equal values in distinct originals are presented as matched, without approval', () => {
  const result = describe('identity.title', card());
  assert.equal(result.code,'MATCHED'); assert.equal(result.attention,false);
  assert.doesNotMatch(result.label,/утвержден|проверен/i);
});
test('repeated references to one original do not count as corroboration', () => {
  const input=card(); input.documents[1].sha256=input.documents[0].sha256;
  assert.equal(describe('identity.title',input).code,'SOURCE');
});
test('OCR remains an actionable notice even if values coincide', () => {
  assert.equal(describe('identity.title',card(undefined,'OCR_TESSERACT')).code,'SCAN');
});
test('source page with reading issue is not quietly matched', () => {
  const input=card(); input.documents[1].pages[0].issue='Unreadable fragment';
  assert.equal(describe('identity.title',input).attention,true);
  assert.equal(describe('identity.title',input).code,'READING_ISSUE');
});
test('a scan corroborated by the same value in a distinct text PDF is matched', () => {
  const input=card(); input.documents[0].fields.title.values[0].method='OCR_TESSERACT';
  assert.equal(describe('identity.title',input).code,'MATCHED');
});
test('the public defense sample has four corroborated identity fields', t => {
  const fs=require('node:fs');
  const path=require('node:path').resolve(__dirname,'../../../target/sample/tz-iteration-2-card.json');
  if (!fs.existsSync(path)) return t.skip('Local sample PDFs are not included in the repository');
  const input=JSON.parse(fs.readFileSync(path,'utf8').replace(/^\uFEFF/,''));
  for (const key of ['applicant','title','degree','specialty']) assert.equal(describe('identity.'+key,input.card).code,'MATCHED');
});
test('different full formulations remain visible even with equal normalized specialty codes', () => {
  assert.equal(describe('identity.title',card(['2.2.13. Радиотехника','2.2.13. Другая формулировка'])).code,'VARIANTS');
});
test('conflict and ambiguity are not hidden by equal extracted candidates', () => {
  for(const status of ['CONFLICT','AMBIGUOUS']) {
    const input=card(); input.canonicalFields.title.status=status;
    assert.equal(describe('identity.title',input).code,status);
  }
});
test('missing evidence is actionable; one readable source is informational', () => {
  assert.equal(describe('identity.title',{}).code,'MISSING');
  assert.equal(describe('identity.title',card(['Тема'])).attention,false);
});
test('participant fields use their own evidence, including missing fields', () => {
  const input=card(); input.documents[0].participants=[{id:'p-1',fields:{name:{values:[{value:'Иванов',page:1,method:'PDF_TEXT'}]}}}];
  assert.equal(describe('participant.p-1.name',input).code,'SOURCE');
  assert.equal(describe('participant.p-1.position',input).code,'MISSING');
});
