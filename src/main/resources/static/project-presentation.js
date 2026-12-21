(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.ProjectPresentation = factory();
})(globalThis, function () {
  'use strict';
  function publicationGroups(calculation) {
    const counted = calculation.countedPublicationIds;
    const uncertain = calculation.uncertainPublicationIds;
    const reported = new Set([...counted, ...uncertain]);
    return [
      ['Засчитаны', counted],
      ['Не сверены или конфликтуют', uncertain],
      ['Не вошли: другая категория или повтор записи', calculation.inputs.filter(p => !reported.has(p.id)).map(p => p.id)]
    ];
  }
  return {publicationGroups};
});
