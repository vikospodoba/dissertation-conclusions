'use strict';

// Evidence presentation does not confer approval of an official conclusion.
((root) => {
  const normalize = value => String(value || '').normalize('NFKC').toLocaleLowerCase('ru')
    .replace(/^на тему\s*[:：]?\s*/, '').replace(/[«»"]/g, '').replace(/\s+/g, ' ').trim();
  const result = (code, label, tone, note, attention = false) => ({code, label, tone, note, attention});
  function identityField(key, card) {
    const saved = card?.canonicalFields?.[key];
    if (saved) return saved;
    // Old snapshots predate the two additional canonical fields. Read their
    // existing evidence without changing the saved snapshot or approving it.
    const candidates = ['workplace', 'supervisor'].includes(key) ? (card?.documents || [])
      .filter(doc => ['ABSTRACT', 'DISSERTATION'].includes(doc.kind) || key === 'workplace' && doc.kind === 'ORGANIZATION_CONCLUSION')
      .flatMap(doc => (doc.fields[key]?.values || []).map((e, i) => ({documentId:doc.id, field:key, evidenceIndex:i,
        value:e.value, normalized:String(e.value || '').normalize('NFKC').replace(/\s+/g, ' ').trim().toLocaleLowerCase('ru')}))) : [];
    const variants = new Set(candidates.map(c => c.normalized));
    const ambiguous = candidates.some(c => new Set(candidates.filter(other => other.documentId === c.documentId).map(other => other.normalized)).size > 1);
    return {status:ambiguous ? 'AMBIGUOUS' : variants.size > 1 ? 'CONFLICT' : candidates.length ? 'REQUIRES_REVIEW' : 'NOT_FOUND',
      suggestedValue:variants.size === 1 ? candidates[0].value : '', candidates};
  }
  function describe(key, card) {
    const docs = card?.documents || [];
    let field, sources = [];
    if (key.startsWith('identity.')) {
      field = identityField(key.slice(9), card);
      for (const candidate of field?.candidates || []) {
        const doc = docs.find(item => item.id === candidate.documentId);
        const evidence = doc?.fields[candidate.field]?.values[candidate.evidenceIndex];
        if (evidence) sources.push({doc, evidence});
      }
    } else if (key.startsWith('review.')) {
      for (const doc of docs) {
        const prefix = `review.${doc.id}.`;
        if (key.startsWith(prefix)) {
          field = doc.fields[key.slice(prefix.length)];
          sources = (field?.values || []).map(evidence => ({doc, evidence}));
        }
      }
    } else {
      for (const doc of docs) for (const person of doc.participants || []) {
        const prefix = `participant.${person.id}.`;
        if (key.startsWith(prefix)) {
          field = person.fields[key.slice(prefix.length)];
          sources = (field?.values || []).map(evidence => ({doc, evidence}));
        }
      }
    }
    if (field?.status === 'CONFLICT') return result('CONFLICT', 'Расхождение', 'danger', 'В документах указаны разные значения. Выберите формулировку по источникам.', true);
    if (field?.status === 'AMBIGUOUS') return result('AMBIGUOUS', 'Несколько вариантов', 'review', 'В одном документе найдено несколько значений.', true);
    if (!sources.length) return result('MISSING', 'Нет данных', 'neutral', 'Добавьте источник или заполните поле вручную.', true);
    if (new Set(sources.map(source => normalize(source.evidence.value))).size > 1) {
      return result('VARIANTS', 'Разные формулировки', 'review', 'Значения отличаются по написанию. Все варианты доступны в источниках.', true);
    }
    const damaged = sources.some(({doc, evidence}) => doc.pages?.find(page => page.number === evidence.page)?.issue);
    const textSource = sources.some(({evidence}) => ['PDF_TEXT', 'TEXT'].includes(evidence.method));
    if (!damaged && textSource && new Set(sources.map(({doc}) => doc.sha256 || doc.id)).size > 1) {
      return result('MATCHED', 'Совпадает в документах', 'success', 'Одинаковое значение найдено в нескольких исходных PDF, включая документ с текстовым слоем.');
    }
    if (damaged) return result('READING_ISSUE', 'Проблема чтения', 'review', 'На странице источника есть проблема чтения. Сверьте поле с оригиналом.', true);
    if (sources.some(({evidence}) => /^OCR/.test(evidence.method || ''))) {
      return result('SCAN', 'Из скана', 'review', 'Текст распознан автоматически. Сверьте это поле с изображением страницы.', true);
    }
    return result('SOURCE', 'Из документа', 'neutral', 'Значение найдено в одном исходном PDF.');
  }
  const api = Object.freeze({describe, identityField});
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.CardPresentation = api;
})(typeof globalThis === 'undefined' ? this : globalThis);
