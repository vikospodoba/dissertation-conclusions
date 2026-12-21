const {test} = require('node:test');
const assert = require('node:assert/strict');
const {publicationGroups} = require('../../main/resources/static/project-presentation.js');
test('publication report separates counted, uncertain and excluded string identifiers', () => {
  const calculation = {countedPublicationIds:['paper-a'], uncertainPublicationIds:['paper-b'], inputs:[
    {id:'paper-a',citation:'Проверенная статья'}, {id:'paper-b',citation:'Неуточнённая категория'},
    {id:'paper-c',citation:'Другая категория'}, {id:'paper-d',citation:'Повтор записи'}
  ]};
  assert.deepEqual(publicationGroups(calculation).map(group=>group[1]), [['paper-a'],['paper-b'],['paper-c','paper-d']]);
});
test('an empty publication calculation produces three empty report groups', () => {
  assert.deepEqual(publicationGroups({countedPublicationIds:[],uncertainPublicationIds:[],inputs:[]}).map(group=>group[1]), [[],[],[]]);
});
