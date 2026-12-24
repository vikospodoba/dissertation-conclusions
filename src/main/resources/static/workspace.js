'use strict';

(() => {
  const $ = id => document.getElementById(id);
  const kinds = {
    DISSERTATION: 'Диссертация', ABSTRACT: 'Автореферат',
    ORGANIZATION_CONCLUSION: 'Заключение организации',
    COMMISSION_DECISION: 'Решение о комиссии', ACCEPTANCE_DECISION: 'Решение о приёме к защите',
    PARTICIPANTS: 'Сведения об участниках', SUPERVISOR_REVIEW: 'Отзыв руководителя',
    OPPONENT_REVIEW: 'Отзыв оппонента', LEADING_ORGANIZATION_REVIEW: 'Отзыв ведущей организации',
    ABSTRACT_REVIEW: 'Отзыв на автореферат', DISSERTATION_REVIEW: 'Отзыв на диссертацию', APPLICANT_STATEMENT: 'Заявление соискателя', EDUCATION: 'Документы об образовании', IMPLEMENTATION_ACT: 'Акт внедрения', SPECIALTY_PASSPORT: 'Паспорт научной специальности'
  };
  const uploadGroups = [
    {id: 'main', title: 'Основные документы', hint: 'Автореферат и полный текст работы.', kinds: ['ABSTRACT', 'DISSERTATION']},
    {id: 'reviews', title: 'Отзывы', hint: 'У каждого вида отзыва отдельный раздел. Можно добавить несколько PDF.',
      kinds: ['SUPERVISOR_REVIEW', 'OPPONENT_REVIEW', 'LEADING_ORGANIZATION_REVIEW', 'ABSTRACT_REVIEW', 'DISSERTATION_REVIEW']},
    {id: 'decisions', title: 'Решения совета', hint: 'Решение о комиссии и решение о приёме к защите.',
      kinds: ['COMMISSION_DECISION', 'ACCEPTANCE_DECISION']},
    {id: 'additional', title: 'Дополнительные документы', hint: 'Заключение организации, сведения об участниках и паспорт специальности.',
      kinds: ['ORGANIZATION_CONCLUSION', 'PARTICIPANTS', 'SPECIALTY_PASSPORT', 'APPLICANT_STATEMENT', 'EDUCATION', 'IMPLEMENTATION_ACT']}
  ];
  const uploadSlots = new Map();
  const reviewKinds = new Set(['SUPERVISOR_REVIEW', 'OPPONENT_REVIEW', 'LEADING_ORGANIZATION_REVIEW', 'ABSTRACT_REVIEW']);
  const labels = {
    passportSpecialty: 'Специальность паспорта', passportPoints: 'Направления исследований паспорта',
    reviewDegree: 'Учёная степень автора отзыва', reviewPosition: 'Должность автора отзыва', reviewOrganization: 'Организация автора отзыва',
    reviewAuthor: 'Автор отзыва', reviewDate: 'Дата отзыва',
    reviewSignature: 'Подпись, должность и организация — исходный фрагмент',
    applicant: 'ФИО соискателя', title: 'Тема диссертации', degree: 'Искомая степень', specialty: 'Научная специальность',
    council: 'Диссертационный совет', supervisor: 'Научный руководитель', workplace: 'Место выполнения работы',
    defenseDate: 'Дата защиты', decisionNumber: 'Номер решения', decisionDate: 'Дата решения',
    name: 'ФИО', organization: 'Организация', position: 'Должность', academicTitle: 'Учёное звание',
    remarks: 'Замечания', publications: 'Публикации', novelty: 'Научная новизна',
    personalContribution: 'Личный вклад', reliability: 'Достоверность', practicalSignificance: 'Практическая значимость', theoreticalSignificance: 'Теоретическая значимость',
    theoreticalSignificance: 'Теоретическая значимость', results: 'Результаты', relevance: 'Актуальность',
    author: 'Автор', assessment: 'Оценка', recommendation: 'Рекомендация', role: 'Роль участника', date: 'Дата',
    decisionKind: 'Вид решения', opponents: 'Оппоненты', leadingOrganization: 'Ведущая организация',
    propositions: 'Положения, выносимые на защиту', characterization: 'Характеристика работы'
  };
  const statuses = {
    REQUIRES_REVIEW: ['Требует проверки', 'review'], CONFLICT: ['Расхождение', 'danger'],
    AMBIGUOUS: ['Несколько вариантов', 'review'], INSUFFICIENT_DATA: ['Недостаточно данных', 'neutral'],
    NOT_FOUND: ['Не найдено', 'neutral'], FOUND: ['Найдено · проверить', 'review'],
    PARTIAL: ['Прочитано частично', 'review'], UNREADABLE: ['Не прочитано', 'danger'],
    EXTRACTED: ['Извлечено · проверить', 'review'], READ: ['Прочитано', 'success'], UNKNOWN: ['Требует уточнения', 'neutral']
  };
  const roles = {OPPONENT: 'Официальный оппонент', SUPERVISOR: 'Научный руководитель',
    CONSULTANT: 'Научный консультант', LEADING_ORGANIZATION: 'Ведущая организация', UNKNOWN: 'Роль не определена'};
  const methods = {DOCX_XML_BLOCKS: 'Текст DOCX: нумерованные фрагменты, без физической пагинации', PDF_TEXT: 'Текстовый слой PDF', TEXT: 'Текстовый слой PDF', OCR: 'Распознавание OCR',
    OCR_TESSERACT: 'Локальное распознавание Tesseract',
    OCR_PADDLE: 'Локальное распознавание PaddleOCR',
    OCRFILES: 'Импорт OCR', OCR_IMPORT: 'Импорт OCR', OCRFILES_TRANSCRIPTION: 'Импорт OCR', NONE: 'Страница не прочитана'};
  const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  const state = {defense: null, snapshot: null, files: [], busy: false, tab: 'upload', source: null,
    pdfUrl: null, pdfDocument: null, pdfRequest: 0, recent: [], sequence: 0,
    review: null, drafts: new Map(), editing: new Set(), job: null, project: null,
    uploadBaseSnapshotId: null, preserveExisting: true, excludedSavedDocuments: new Set()};
  const recentKey = 'dissertation.recent-defenses.v1';

  function node(tag, className, text) {
    const element = document.createElement(tag);
    if (className) element.className = className;
    if (text !== undefined) element.textContent = text;
    return element;
  }
  function button(text, className, action) {
    const element = node('button', className, text);
    element.type = 'button'; element.addEventListener('click', action); return element;
  }
  function badge(status) {
    const [text, style] = statuses[status] || ['Требует проверки', 'review'];
    return node('span', `pill ${style}`, text);
  }
  function announce(message) { $('notice').textContent = message; $('notice').hidden = !message; }
  function showError(error) {
    $('error').textContent = error instanceof Error ? error.message : String(error);
    $('error').hidden = false;
    $('error').scrollIntoView({block: 'nearest', behavior: 'smooth'});
  }
  function clearMessages() { $('error').hidden = true; announce(''); }
  function issueText(issue) {
    return issue.replace(/OCR не настроен: задайте documents\.ocr\.executable/g,
      'Текст страницы не удалось надёжно прочитать. Требуется распознавание OCR.');
  }
  function apiPath() { return `/api/v1/defenses/${encodeURIComponent(state.defense.id)}/document-extractions`; }
  function jobPath() { return `/api/v1/defenses/${encodeURIComponent(state.defense.id)}/extraction-jobs`; }
  function jobKey() { return `dissertation.extraction-job.${state.defense.id}`; }
  async function monitorJob(jobId) {
    const defenseId = state.defense.id;
    try {
      const job = await request(`${jobPath()}/${encodeURIComponent(jobId)}`);
      if (state.defense.id !== defenseId) return;
      state.job = job;
      $('processing').hidden = false;
      $('processing').querySelector('strong').textContent = job.state === 'QUEUED' ? 'Комплект сохранён и ожидает обработки' : `Обработка документов · попытка ${job.attempts}`;
      $('processing').querySelector('p').textContent = 'Файлы уже на сервере. Страницу можно закрыть: после возвращения статус восстановится.';
      if (['QUEUED', 'RUNNING'].includes(job.state)) { setTimeout(() => monitorJob(jobId), 2000); return; }
      $('processing').hidden = true;
      if (job.state === 'SUCCEEDED') {
        try { localStorage.removeItem(jobKey()); } catch { /* Processing does not depend on local storage. */ }
        state.job = null;
        if (state.busy || state.drafts.size || state.files.length) { announce('Документы обработаны и сохранены. Нажмите «Обновить результат», когда закончите текущие правки.'); return; }
        await busy(async () => {
          const snapshot = await request(`${apiPath()}/${encodeURIComponent(job.resultSnapshotId)}`);
          await openSnapshot(snapshot); showTab('card'); announce(`Версия ${snapshot.version} сохранена. Обработка завершена.`);
        });
      } else {
        showError(new Error(job.error || 'Обработка не завершена.'));
        if (job.state === 'FAILED' && job.attempts < 3) {
          const retry = button('Повторить обработку сохранённых файлов', 'button secondary', () => busy(async () => {
            await request(`${jobPath()}/${jobId}/retry`, {method:'POST'}); retry.remove(); setTimeout(() => monitorJob(jobId), 500);
          })); $('error').append(document.createElement('br'), retry);
        }
      }
    } catch (error) {
      if (state.defense.id !== defenseId) return;
      showError(error); setTimeout(() => monitorJob(jobId), 6000);
    }
  }
  async function resumeJob() {
    const jobs = await request(jobPath());
    const active = jobs.find(j => ['QUEUED','RUNNING'].includes(j.state));
    if (active) { monitorJob(active.id); return; }
    try { const job = localStorage.getItem(jobKey()); if (job && uuid.test(job)) monitorJob(job); } catch { /* Manual refresh remains available. */ }
  }
  function originalPath(doc) {
    return `${apiPath()}/${encodeURIComponent(state.snapshot.id)}/documents/${encodeURIComponent(doc.id)}/original`;
  }
  function correctionsPath(snapshotId = state.snapshot.id) { return `${apiPath()}/${encodeURIComponent(snapshotId)}/corrections`; }
  const owns = (object, key) => Object.prototype.hasOwnProperty.call(object, key);
  function originalValue(key) { return state.review?.originalValues[key] ?? ''; }
  function savedValue(key) { return owns(state.review?.values || {}, key) ? state.review.values[key] : originalValue(key); }
  function effectiveValue(key) {
    const change = state.drafts.get(key);
    return change ? (change.operation === 'RESET' ? originalValue(key) : change.value) : savedValue(key);
  }
  function isManual(key) {
    return state.drafts.has(key) ? state.drafts.get(key).operation === 'SET' : owns(state.review?.values || {}, key);
  }
  async function request(url, options = {}) {
    let response;
    try { response = await fetch(url, {...options, headers: {Accept: 'application/json', ...options.headers}}); }
    catch { throw new Error('Нет связи с Java-приложением. Проверьте, что сервер запущен. Перед повторной загрузкой нажмите «Обновить результат»: предыдущий запрос мог сохраниться.'); }
    if (response.status === 404 && options.allowMissing) return null;
    if (!response.ok) {
      let problem;
      try { problem = await response.json(); } catch { problem = {}; }
      if (response.status === 413) throw new Error('Комплект превышает лимит сервера: до 30 МБ на PDF и до 150 МБ на запрос.');
      if (response.status === 404) throw new Error('Защита или версия не найдена. В режиме dev данные исчезают после остановки сервера. Создайте новую защиту или откройте существующую ссылку.');
      if (response.status === 409) throw new Error('Правки уже изменены в другом окне. Ваш черновик сохранён на этой странице. Нажмите «Обновить сохранённые правки», сверьте значения и повторите сохранение.');
      const details = problem.detail || problem.message || problem.title;
      throw new Error(`Не удалось выполнить запрос (${response.status}).${details ? ` ${details}` : ' Проверьте данные и повторите.'}`);
    }
    return response.json();
  }
  async function busy(action) {
    if (state.busy) return;
    state.busy = true;
    document.querySelectorAll('button, input, select, textarea').forEach(element => {
      element.dataset.wasDisabled = String(element.disabled); element.disabled = true;
    });
    $('main').setAttribute('aria-busy', 'true');
    try { await action(); } catch (error) { showError(error); }
    finally {
      state.busy = false;
      document.querySelectorAll('[data-was-disabled]').forEach(element => {
        element.disabled = element.dataset.wasDisabled === 'true'; delete element.dataset.wasDisabled;
      });
      $('main').removeAttribute('aria-busy');
      renderFiles();
      updateTabs();
    }
  }
  function saveLocation() {
    const url = new URL(location.href);
    url.search = '';
    if (state.defense) url.searchParams.set('defense', state.defense.id);
    if (state.snapshot) url.searchParams.set('snapshot', state.snapshot.id);
    history.replaceState(null, '', url);
  }
  function rememberDefense() {
    const current = {id: state.defense.id, name: state.defense.applicantName};
    state.recent = [current, ...state.recent.filter(item => item.id !== current.id)].slice(0, 7);
    try { localStorage.setItem(recentKey, JSON.stringify(state.recent)); } catch { /* Navigation still works without local storage. */ }
    renderRecent();
  }
  function renderRecent() {
    $('recent-defenses').replaceChildren();
    if (!state.recent.length) $('recent-defenses').append(node('p', 'recent-empty', 'Пока нет открытых карточек'));
    state.recent.forEach(item => {
      const link = node('a', item.id === state.defense?.id ? 'current' : '', item.name);
      link.href = `/?defense=${encodeURIComponent(item.id)}`;
      link.addEventListener('click', event => {
        if (state.busy) event.preventDefault();
        else if (state.files.length && !confirm('Выбранные PDF ещё не загружены. Перейти к другой защите?')) event.preventDefault();
      });
      $('recent-defenses').append(link);
    });
  }
  let archiveOffset = 0, archiveRequest = 0;
  async function loadArchive() {
    const requestId = ++archiveRequest;
    $('archive-status').textContent = 'Загрузка списка…';
    $('archive-prev').disabled = true; $('archive-next').disabled = true;
    try {
      const rows = await request(`/api/v1/defense-projects?query=${encodeURIComponent($('archive-query').value.trim())}&offset=${archiveOffset}&limit=25`);
      if (requestId !== archiveRequest) return;
      $('archive-list').replaceChildren();
      rows.forEach(entry => {
        const item = entry.defense, names = {NO_PROJECT:'Проект не создан', DRAFT:'Черновик', PROJECT_CHECKED:'Проект проверен', ACCEPTED:'Принято', FORMALIZED:'Оформлено', NEGATIVE_VOTE:'Отрицательный результат'};
        const link = node('a', 'archive-link', `${item.applicantName} · ${item.councilCode} · ${item.scheduledDate} · ${names[entry.status] || entry.status}`);
        link.href = `/?defense=${encodeURIComponent(item.id)}`; $('archive-list').append(link);
      });
      $('archive-status').textContent = rows.length ? `Записи ${archiveOffset + 1}–${archiveOffset + rows.length}. Список хранится на сервере.` : 'Защиты не найдены.';
      $('archive-prev').disabled = archiveOffset === 0; $('archive-next').disabled = rows.length < 25;
    } catch (error) { if (requestId === archiveRequest) $('archive-status').textContent = error.message; }
  }
  $('archive-search-form').addEventListener('submit', event => { event.preventDefault(); archiveOffset = 0; loadArchive(); });
  $('archive-prev').addEventListener('click', () => { archiveOffset = Math.max(0, archiveOffset - 25); loadArchive(); });
  $('archive-next').addEventListener('click', () => { archiveOffset += 25; loadArchive(); });
  $('defense-archive').addEventListener('toggle', () => { if ($('defense-archive').open) loadArchive(); });
  function showDefense() {
    $('setup-section').hidden = true; $('defense-section').hidden = false;
    $('defense-name').textContent = state.review ? effectiveValue('identity.applicant') || 'ФИО не указано' : state.defense.applicantName;
    const date = new Intl.DateTimeFormat('ru-RU').format(new Date(`${state.defense.scheduledDate}T12:00:00`));
    $('defense-meta').textContent = `При создании: совет ${state.defense.councilCode} · ${state.defense.degree === 'DOCTOR' ? 'Доктор наук' : 'Кандидат наук'} · ${date}`;
    $('page-description').textContent = 'Загрузка документов и сверка извлечённых сведений.';
    $('version-label').textContent = state.snapshot ? `Версия ${state.snapshot.version}` : 'Без документов';
    let projectLink = document.getElementById('open-conclusion-project');
    if (!projectLink) {
      projectLink = node('a', 'button primary', 'Подготовить заключение →');
      projectLink.id = 'open-conclusion-project';
      $('load-latest').parentElement.append(projectLink);
    }
    projectLink.hidden = !state.snapshot;
    projectLink.href = `/project.html?defense=${encodeURIComponent(state.defense.id)}${state.snapshot ? `&snapshot=${encodeURIComponent(state.snapshot.id)}` : ''}`;
  }
  function updateTabs() {
    document.querySelectorAll('[data-tab]').forEach(tab => {
      tab.disabled = state.busy || (tab.dataset.tab !== 'upload' && !state.snapshot);
      tab.setAttribute('aria-selected', String(tab.dataset.tab === state.tab));
      tab.tabIndex = tab.dataset.tab === state.tab ? 0 : -1;
    });
  }
  function showTab(tab, focus = false) {
    state.tab = tab;
    ['upload', 'card', 'documents', 'participants'].forEach(name => { $(`view-${name}`).hidden = name !== tab; });
    $('review-layout').hidden = tab === 'upload'; updateTabs();
    if (focus) $(`tab-${tab}`).focus();
  }
  function resetSource() {
    state.source = null; state.pdfRequest++;
    if (state.pdfUrl) URL.revokeObjectURL(state.pdfUrl);
    state.pdfUrl = null; state.pdfDocument = null;
    $('pdf-image').removeAttribute('src'); $('pdf-image').hidden = true;
    $('source-empty').hidden = false; $('source-content').hidden = true;
  }
  function guessKind(filename) {
    const name = filename.toLowerCase();
    if (/passport|pasport|паспорт/.test(name)) return 'SPECIALTY_PASSPORT';
    if (/avtoreferat|автореферат/.test(name) && /otzyv|отзыв/.test(name)) return 'ABSTRACT_REVIEW';
    if (/otzyv|отзыв/.test(name)) {
      if (/rukovod|руковод/.test(name)) return 'SUPERVISOR_REVIEW';
      if (/vedush|ведущ/.test(name)) return 'LEADING_ORGANIZATION_REVIEW';
      if (/opponent|оппонент/.test(name)) return 'OPPONENT_REVIEW';
      return '';
    }
    if (/svedeni|сведения/.test(name)) return 'PARTICIPANTS';
    if (/priem|при[её]м/.test(name)) return 'ACCEPTANCE_DECISION';
    if (/komissi|комисси/.test(name)) return 'COMMISSION_DECISION';
    if (/zaklyuchenie-organiz|заключение.организ/.test(name)) return 'ORGANIZATION_CONCLUSION';
    if (/avtoreferat|автореферат/.test(name)) return 'ABSTRACT';
    if (/dissertatsiya|диссертация/.test(name)) return 'DISSERTATION';
    return '';
  }
  function size(bytes) { return `${(bytes / 1024 / 1024).toLocaleString('ru-RU', {maximumFractionDigits: 1})} МБ`; }
  function selectedFiles() { return [...new Set(state.files.map(item => item.file))]; }
  async function addFiles(files, kind = '') {
    if (state.busy || !files.length) return;
    clearMessages();
    try {
      if (state.files.length + files.length > 40) throw new Error('Можно добавить не более 40 PDF в один комплект.');
      const total = [...selectedFiles(), ...files].reduce((sum, file) => sum + file.size, 0);
      if (total > 149 * 1024 * 1024) throw new Error('Размер комплекта слишком велик. Оставьте менее 149 МБ: остальное место нужно для описания запроса.');
      for (const file of files) {
        if (!/\.(pdf|docx)$/i.test(file.name)) throw new Error(`«${file.name}»: выберите PDF или DOCX.`);
        if (file.size > 30 * 1024 * 1024) throw new Error(`«${file.name}» превышает лимит 30 МБ.`);
        const header = new TextDecoder().decode(await file.slice(0, 5).arrayBuffer());
        if (/\.pdf$/i.test(file.name) ? header !== '%PDF-' : !header.startsWith('PK')) throw new Error(`«${file.name}»: содержимое не соответствует расширению. Проверьте исходный файл.`);
      }
      files.forEach(file => {
        if (!state.files.some(item => item.file.name === file.name && item.file.size === file.size && item.file.lastModified === file.lastModified))
          state.files.push({id: ++state.sequence, file, kind: kind || guessKind(file.name), fromPage: '', toPage: ''});
      });
      renderFiles();
      announce(kind ? `${kinds[kind]}: файлы выбраны. Нажмите «Извлечь и сохранить», чтобы записать их на сервер.`
        : 'Файлы распределены по разделам. Проверьте типы и нажмите «Извлечь и сохранить».');
    } catch (error) { showError(error); }
    finally { $('pdf-files').value = ''; }
  }
  function initializeUploadSlots() {
    for (const group of uploadGroups) {
      const section = node('section', 'upload-group'); section.id = `upload-${group.id}`;
      section.setAttribute('aria-labelledby', `${section.id}-title`);
      const title = node('h3', '', group.title); title.id = `${section.id}-title`;
      section.append(title, node('p', 'muted upload-group-hint', group.hint));
      const grid = node('div', 'document-slot-grid');
      for (const kind of group.kinds) {
        const slot = node('article', 'document-slot'); slot.dataset.kind = kind;
        slot.setAttribute('aria-labelledby', `slot-title-${kind}`);
        const head = node('div', 'document-slot-head');
        const name = node('h4', '', kinds[kind]); name.id = `slot-title-${kind}`;
        const status = node('span', 'slot-status'); head.append(name, status);
        const saved = node('div', 'slot-saved');
        const selected = node('div', 'slot-selected');
        const empty = node('p', 'slot-empty', 'Пока нет файлов');
        const picker = node('div', 'slot-picker');
        const label = node('label', 'button secondary file-button', 'Добавить PDF / DOCX');
        const input = node('input'); input.id = `slot-file-${kind}`; input.type = 'file';
        input.accept = '.pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document'; input.multiple = true;
        input.setAttribute('aria-label', `Добавить PDF или DOCX: ${kinds[kind]}`);
        input.addEventListener('change', async event => {
          const files = [...event.target.files]; await addFiles(files, kind); input.value = '';
        });
        label.append(input); picker.append(label, node('span', '', 'или перетащите PDF / DOCX в этот раздел'));
        slot.append(head, saved, selected, empty, picker);
        ['dragover', 'dragenter'].forEach(eventName => slot.addEventListener(eventName, event => {
          event.preventDefault(); event.stopPropagation(); if (!state.busy) slot.classList.add('dragging');
        }));
        slot.addEventListener('dragleave', event => { if (!slot.contains(event.relatedTarget)) slot.classList.remove('dragging'); });
        slot.addEventListener('drop', event => {
          event.preventDefault(); event.stopPropagation(); slot.classList.remove('dragging'); addFiles([...event.dataTransfer.files], kind);
        });
        uploadSlots.set(kind, {slot, status, saved, selected, empty}); grid.append(slot);
      }
      section.append(grid); $('document-slots').append(section);
    }
  }
  function renderFiles() {
    $('file-list').replaceChildren();
    if (state.uploadBaseSnapshotId !== (state.snapshot?.id || null)) {
      state.uploadBaseSnapshotId = state.snapshot?.id || null; state.preserveExisting = true; state.excludedSavedDocuments.clear();
    }
    $('retain-options').hidden = !state.snapshot;
    $('preserve-existing').checked = state.preserveExisting;
    const savedDocuments = state.snapshot?.card.documents || [];
    for (const [kind, controls] of uploadSlots) {
      const saved = savedDocuments.filter(doc => doc.kind === kind);
      const selected = state.files.filter(item => item.kind === kind);
      controls.saved.replaceChildren(); controls.selected.replaceChildren();
      controls.saved.hidden = saved.length === 0; controls.selected.hidden = selected.length === 0;
      controls.empty.hidden = saved.length > 0 || selected.length > 0;
      controls.slot.classList.toggle('has-files', saved.length > 0 || selected.length > 0);
      controls.status.textContent = [saved.length ? `Сохранено: ${saved.length}` : '', selected.length ? `К загрузке: ${selected.length}` : ''].filter(Boolean).join(' · ') || 'Нет файлов';
      if (saved.length) {
        controls.saved.append(node('p', 'slot-list-label', `Сохранено в версии ${state.snapshot.version}`));
        for (const doc of saved) {
          const link = node('a', 'saved-file-link', doc.filename); link.href = originalPath(doc); link.download = doc.filename;
          link.setAttribute('aria-label', `Скачать сохранённый PDF: ${doc.filename}`);
          const row = node('div', 'saved-file-row'); row.append(node('span', 'pdf-icon', 'PDF'), link); controls.saved.append(row);
          const label = node('label', 'retain-document'); const keep = node('input'); keep.type = 'checkbox';
          keep.setAttribute('aria-label', `Перенести ${doc.filename} · ${kinds[doc.kind]} · ${documentPageRange(doc)}`);
          keep.checked = state.preserveExisting && !state.excludedSavedDocuments.has(doc.id);
          keep.disabled = state.busy || !state.preserveExisting;
          keep.addEventListener('change', () => { if (state.busy) return; if (keep.checked) state.excludedSavedDocuments.delete(doc.id); else state.excludedSavedDocuments.add(doc.id); renderFiles(); });
          label.append(keep, node('span', '', 'Перенести этот документ в новую версию')); controls.saved.append(label);
          if (doc.pages.length) controls.saved.append(node('p', 'saved-page-range', `Страницы PDF: ${doc.pages[0].number}–${doc.pages[doc.pages.length - 1].number}`));
        }
      }
      if (selected.length) controls.selected.append(node('p', 'slot-list-label', state.snapshot ? 'Выбрано для новой версии' : 'Выбрано для сохранения'));
    }
    for (const item of state.files) {
      const slot = uploadSlots.get(item.kind);
      const row = node('div', slot ? 'file-row slot-file-row' : 'file-row');
      const info = node('div', 'file-info'); info.append(node('span', 'pdf-icon', 'PDF'));
      const description = node('div'); description.append(node('span', 'file-name', item.file.name), node('span', 'file-size', size(item.file.size)));
      const siblings = state.files.filter(other => other.file === item.file && other.kind === item.kind);
      const entryLabel = siblings.length > 1 ? ` · запись ${siblings.indexOf(item) + 1}` : '';
      if (entryLabel) description.append(node('span', 'review-entry-label', `Отзыв ${siblings.indexOf(item) + 1} · задайте его страницы`));
      info.append(description);
      const kindControl = node('div', 'kind-control');
      const kindLabel = node('label', '', 'Тип документа'); kindLabel.htmlFor = `kind-${item.id}`;
      const select = node('select'); select.id = `kind-${item.id}`; select.setAttribute('aria-label', `Тип документа ${item.file.name}`);
      const empty = node('option', '', 'Выберите тип'); empty.value = ''; select.append(empty);
      Object.entries(kinds).forEach(([value, name]) => { const option = node('option', '', name); option.value = value; select.append(option); });
      select.value = item.kind; select.addEventListener('change', () => {
        if (state.busy) return;
        item.kind = select.value; renderFiles();
        if (item.kind) { $(`slot-file-${item.kind}`).focus(); announce(`«${item.file.name}» перемещён в раздел «${kinds[item.kind]}».`); }
      });
      kindControl.append(kindLabel, select);
      const range = node('div', 'range-control');
      range.append(node('label', '', /\.docx$/i.test(item.file.name) ? 'Фрагменты DOCX' : 'Страницы PDF'));
      const inputs = node('div', 'range-inputs');
      for (const [key, placeholder, label] of [['fromPage', '1', 'С первой страницы'], ['toPage', 'Все', 'По страницу']]) {
        const input = node('input'); input.type = 'number'; input.min = '1'; input.max = '1000'; input.step = '1';
        input.value = item[key]; input.placeholder = placeholder; input.setAttribute('aria-label', `${label}: ${item.file.name}${entryLabel}`);
        input.addEventListener('input', () => { item[key] = input.value; });
        if (key === 'toPage') inputs.append(node('span', '', '–'));
        inputs.append(input);
      }
      range.append(inputs);
      const remove = button('×', 'icon-button', () => { if (state.busy) return; state.files = state.files.filter(file => file.id !== item.id); renderFiles(); });
      remove.setAttribute('aria-label', `Убрать ${item.file.name}${entryLabel} из загрузки`);
      if (slot) { row.append(info, range, remove); slot.selected.append(row); }
      else { row.append(info, kindControl, range, remove); $('file-list').append(row); }
      if (reviewKinds.has(item.kind) && siblings[0] === item) {
        const duplicate = button('Ещё отзыв из этого PDF', 'button quiet add-review-range', () => {
          if (state.busy) return;
          if (state.files.length >= 40) { showError(new Error('Можно добавить не более 40 документов в комплект.')); return; }
          state.files.push({id: ++state.sequence, file: item.file, kind: item.kind, fromPage: '', toPage: ''});
          renderFiles(); announce('Добавлен отдельный отзыв. Укажите непересекающиеся страницы каждого отзыва из этого PDF.');
        });
        duplicate.setAttribute('aria-label', `Добавить ещё отзыв из ${item.file.name}`); row.append(duplicate);
      }
    }
    $('unassigned-files').hidden = !state.files.some(item => !uploadSlots.has(item.kind));
    $('upload-version-note').hidden = !state.snapshot;
    const retained = state.snapshot && state.preserveExisting ? savedDocuments.filter(d => !state.excludedSavedDocuments.has(d.id)) : [];
    $('upload-version-note').textContent = state.snapshot
      ? state.preserveExisting ? `Из версии ${state.snapshot.version} переносим ${retained.length} документов и добавляем ${state.files.length} новых. Сохранённые документы не проходят повторный OCR. Предыдущая версия остаётся в истории.`
        : `Новая версия будет содержать только выбранные файлы. Комплект и ручные исправления версии ${state.snapshot.version} сохраняются по её ссылке.` : '';
    $('upload-actions').hidden = state.files.length === 0;
    $('upload-total').textContent = `В новой версии: ${retained.length + state.files.length} документов · загружается файлов: ${selectedFiles().length} · ${size(selectedFiles().reduce((sum, file) => sum + file.size, 0))}`;
  }
  function sourceButton(doc, evidence, prefix) {
    const text = `${prefix || kinds[doc.kind] || 'Документ'} · ${evidence.method === 'DOCX_XML_BLOCKS' ? 'фрагмент' : 'стр.'} ${evidence.page} ↗`;
    const element = button(text, 'source-button', () => openSource(doc, evidence));
    element.title = doc.filename;
    element.setAttribute('aria-label', `${text}. ${doc.filename}`);
    return element;
  }
  function renderSnapshot(snapshot) {
    state.snapshot = snapshot; resetSource(); saveLocation(); showDefense();
    const docs = snapshot.card.documents;
    const participants = docs.flatMap(doc => doc.participants || []);
    $('document-count').textContent = docs.length; $('participant-count').textContent = participants.length;
    renderIdentityFields(); renderDocuments(docs); renderParticipants(docs); renderReviewInfo(); renderFiles(); updateTabs();
  }
  function renderIdentityFields() {
    const docs = state.snapshot.card.documents;
    $('identity-fields').replaceChildren();
    for (const key of ['applicant', 'title', 'degree', 'specialty', 'workplace', 'supervisor']) {
      const field = CardPresentation.identityField(key, state.snapshot.card);
      const card = node('article', 'field-card');
      card.id = `field-${key}`;
      const fieldKey = `identity.${key}`;
      const head = editableHead(fieldKey, labels[key], field.status); card.append(head);
      const value = field.suggestedValue;
      card.append(editableValue(fieldKey, labels[key]));
      const groups = new Map();
      for (const candidate of field.candidates) {
        const doc = docs.find(item => item.id === candidate.documentId);
        const evidence = doc?.fields[candidate.field]?.values[candidate.evidenceIndex];
        if (!doc || !evidence) continue;
        const key = value ? 'all' : candidate.normalized;
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push({doc, evidence, value: candidate.value});
      }
      groups.forEach(items => {
        const group = node('div', 'candidate-item');
        if (!value) group.append(node('p', 'candidate-value', items[0].value));
        const sources = node('div', 'field-sources');
        items.forEach(item => sources.append(sourceButton(item.doc, item.evidence)));
        group.append(sources); card.append(group);
      });
      $('identity-fields').append(card);
    }
    renderAttention();
  }
  function renderAttention() {
    const docs = state.snapshot.card.documents;
    const issues = ['applicant', 'title', 'degree', 'specialty', 'workplace', 'supervisor'].map(key => ({key,
      description: CardPresentation.describe(`identity.${key}`, state.snapshot.card)}));
    const matched = issues.filter(item => item.description.code === 'MATCHED' && !isManual(`identity.${item.key}`)).length;
    $('review-stats').replaceChildren();
    for (const [number, label] of [[docs.length, 'документов в комплекте'], [matched, 'основных полей совпадают в источниках'],
      [docs.filter(doc => doc.reasons.length).length, 'документов с предупреждениями']]) {
      const stat = node('div', 'stat'); stat.append(node('strong', '', number), node('span', '', label)); $('review-stats').append(stat);
    }
    const panel = $('card-attention'); panel.replaceChildren();
    const unresolved = issues.filter(item => item.description.attention && !projectConfirmed(`identity.${item.key}`) &&
      !(isManual(`identity.${item.key}`) && effectiveValue(`identity.${item.key}`).trim()));
    panel.hidden = !unresolved.length && !docs.some(doc => doc.reasons.length);
    if (panel.hidden) return;
    panel.append(node('h3', '', 'Что нужно уточнить'));
    unresolved.forEach(({key, description}) => panel.append(button(`${labels[key]}: ${description.label.toLowerCase()}`, 'attention-link', () => {
      document.getElementById(`field-${key}`).scrollIntoView({block:'center', behavior:'smooth'});
    })));
    docs.filter(doc => doc.reasons.length).forEach(doc => panel.append(button(`${kinds[doc.kind]}: ${issueText(doc.reasons[0])}`, 'attention-link', () => {
      showTab('documents');
      const source = doc.remarks?.find(remark => remark.status === 'PARTIAL')?.sources[0];
      const page = doc.pages.find(page => page.issue) || doc.pages[0];
      if (source || page) openSource(doc, source || {page:page.number, start:0, end:0, quote:''});
    })));
  }
  function renderDocumentField(doc, key, field, context = '') {
    const group = node('div', 'document-field');
    group.append(node('span', 'field-label', context || labels[key] || (key.startsWith('passportPoint.') ? `Пункт паспорта ${key.slice(14)}` : key)));
    if (!field.values.length) group.append(node('p', 'muted', field.status === 'требуется ручная проверка'
      ? 'Недостаточно прочитанных данных — требуется ручная проверка' : 'Не найдено в прочитанных страницах'));
    for (const evidence of field.values) {
      const value = node('div', 'candidate-item'); value.append(node('p', 'candidate-value', evidence.value));
      const sources = node('div', 'field-sources'); sources.append(sourceButton(doc, evidence, 'Источник'));
      value.append(sources); group.append(value);
    }
    return group;
  }
  function documentPageRange(doc) {
    const first = doc.pages[0]?.number;
    const last = doc.pages[doc.pages.length - 1]?.number;
    return first == null ? '—' : first === last ? String(first) : `${first}–${last}`;
  }
  function renderDocuments(docs) {
    $('documents-list').replaceChildren();
    docs.forEach(doc => {
      const card = node('article', 'document-card'); const head = node('div', 'document-heading');
      const title = node('div'); title.append(node('h3', '', doc.filename), node('p', '', `${kinds[doc.kind] || doc.kind} · стр. ${documentPageRange(doc)} · страниц без ошибок чтения: ${doc.pages.filter(page => page.text && !page.issue).length} из ${doc.pages.length}`));
      head.append(node('span', 'pdf-icon', 'PDF'), title, badge(doc.status)); card.append(head);
      if (doc.reasons.length) {
        const reasons = node('ul', 'document-reasons'); doc.reasons.forEach(reason => reasons.append(node('li', '', issueText(reason)))); card.append(reasons);
      }
      const page = doc.pages[0];
      if (page) card.append(sourceButton(doc, {page: page.number, start: 0, end: 0, quote: ''}, 'Открыть документ'));
      if (reviewKinds.has(doc.kind)) {
        const metadata = node('section', 'review-remarks');
        metadata.append(node('h4', '', 'Реквизиты отзыва'));
        metadata.append(node('p', 'muted', 'Проверьте реквизиты по оригиналу. Можно исправить найденное или заполнить пропуски; изменения сохраняются отдельно от исходного извлечения.'));
        for (const key of ['reviewAuthor', 'reviewDegree', 'reviewPosition', 'reviewDate', 'reviewOrganization', 'assessment']) {
          const fieldKey = `review.${doc.id}.${key}`;
          const label = `${labels[key]} · ${doc.filename} · стр. ${documentPageRange(doc)}`;
          const field = node('div', 'document-field');
          field.append(editableHead(fieldKey, labels[key], 'REQUIRES_REVIEW'));
          // Include the document in accessible names to distinguish reviews in a collection.
          field.querySelector('.edit-button').setAttribute('aria-label', `Изменить: ${label}`);
          field.append(editableValue(fieldKey, label));
          for (const evidence of doc.fields[key]?.values || []) field.append(sourceButton(doc, evidence, 'Источник'));
          metadata.append(field);
        }
        if (doc.fields.reviewSignature) metadata.append(renderDocumentField(doc, 'reviewSignature', doc.fields.reviewSignature));
        card.append(metadata);
      }
      if (doc.remarks?.length) {
        const remarks = node('section', 'review-remarks'); remarks.append(node('h4', '', `Отдельные замечания (${doc.remarks.length})`));
        doc.remarks.forEach(remark => {
          const item = node('div', 'review-remark');
          item.append(node('h5', '', `Замечание ${remark.number}`), node('p', 'candidate-value', remark.text));
          if (remark.status === 'PARTIAL') item.append(node('p', 'remark-warning', 'Полнота замечания не подтверждена — проверьте границы и страницы.'));
          const sources = node('div', 'field-sources');
          remark.sources.forEach(source => sources.append(sourceButton(doc, source, 'Фрагмент замечания')));
          item.append(sources); remarks.append(item);
        });
        card.append(remarks);
      }
      const publications=Object.entries(doc.fields).filter(([key])=>/^publication\.\d+$/.test(key));
      if(publications.length){
        const block=node('section','review-remarks');block.append(node('h4','',`Публикации автора (${publications.length})`));
        block.append(node('p','muted','Категории приведены в формулировке источника. Учитываемую категорию и запись проверяют отдельно в проекте заключения.'));
        publications.forEach(([key,field])=>{
          const item=node('div','review-remark');item.append(node('h5','',`Публикация ${key.split('.')[1]}`),node('p','',field.values.map(e=>e.value).join(' ')));
          const category=doc.fields[`publicationCategory.${key.split('.')[1]}`];
          if(category?.values.length)item.append(node('p','muted',category.values.map(e=>e.value).join(' ')));
          [...field.values,...(category?.values||[])].forEach(e=>item.append(sourceButton(doc,e,'Источник')));block.append(item);
        });card.append(block);
      }
      const otherFields = Object.entries(doc.fields).filter(([key]) => !(reviewKinds.has(doc.kind) && (['reviewAuthor', 'reviewDegree', 'reviewPosition', 'reviewDate', 'reviewOrganization', 'reviewSignature', 'assessment'].includes(key))) && (key !== 'remarks' || !doc.remarks?.length) && !/^publication(?:Category)?\.\d+$/.test(key));
      const details = node('details'); details.append(node('summary', '', `Извлечённые поля (${otherFields.length})`));
      otherFields
        .forEach(([key, field]) => details.append(renderDocumentField(doc, key, field,
          reviewKinds.has(doc.kind) && key === 'author' ? 'Упоминания ФИО в тексте (роль не установлена)'
            : reviewKinds.has(doc.kind) && key === 'date' ? 'Упоминания дат (назначение не установлено)' : '')));
      card.append(details); $('documents-list').append(card);
    });
  }
  function renderParticipants(docs) {
    $('participants-list').replaceChildren(); let count = 0;
    docs.forEach(doc => (doc.participants || []).forEach(person => {
      count++;
      const card = node('article', 'participant-card');
      card.append(node('span', 'pill neutral', roles[person.role] || 'Роль не определена'));
      const nameKey = person.role === 'LEADING_ORGANIZATION' ? 'organization' : 'name';
      const name = effectiveValue(`participant.${person.id}.${nameKey}`) || 'Название не определено';
      card.setAttribute('aria-label', `${roles[person.role] || 'Участник'}: ${name}`);
      const fields = person.role === 'LEADING_ORGANIZATION' ? ['organization'] : ['name', 'degree', 'academicTitle', 'organization', 'position'];
      fields.forEach(key => {
        const fieldKey = `participant.${person.id}.${key}`;
        const label = key === 'degree' ? 'Учёная степень участника' : labels[key];
        const section = node('div', 'document-field');
        const identity = key === nameKey;
        const head = editableHead(fieldKey, identity ? name : label, 'REQUIRES_REVIEW', identity ? 'h3' : 'span');
        if (identity) head.querySelector('.field-label').classList.add('participant-name');
        head.querySelector('.edit-button').setAttribute('aria-label', `Изменить: ${label} · ${name}`);
        section.append(head, editableValue(fieldKey, `${label} · ${name}`, identity));
        if (identity) section.append(node('p', 'participant-source', doc.filename));
        const sources = node('div', 'field-sources');
        (person.fields[key]?.values || []).forEach(evidence => sources.append(sourceButton(doc, evidence, 'Источник извлечения')));
        section.append(sources); card.append(section);
      });
      $('participants-list').append(card);
    }));
    if (!count) {
      const empty = node('div', 'empty-state'); empty.append(node('h3', '', 'Участники не выделены'), node('p', '', 'Загрузите PDF с типом «Сведения об участниках». Участники выделяются из таблицы с явными подписями ролей; их отсутствие здесь не означает отсутствия в деле.'));
      $('participants-list').append(empty);
    }
  }
  async function openSnapshot(snapshot) {
    const review = await request(correctionsPath(snapshot.id));
    state.project = await request(`/api/v1/defenses/${state.defense.id}/conclusion-project`, {allowMissing:true});
    state.review = review; state.drafts.clear(); state.editing.clear(); $('correction-comment').value = '';
    renderSnapshot(snapshot);
  }
  function projectConfirmed(key) {
    const project = state.project;
    if (!project || project.snapshotId !== state.snapshot?.id || project.cardRevision !== state.review?.revision || state.drafts.has(key)) return null;
    const projectKey = key.startsWith('review.') ? key.replace(/^review\./,'document.') : key;
    return project.facts.find(f => f.key === projectKey && f.confirmed && f.value === effectiveValue(key));
  }
  function setReviewBadge(element, key, fallback) {
    let style, text;
    element.title = '';
    if (state.drafts.has(key)) { style = 'review'; text = 'Не сохранено'; }
    else if (projectConfirmed(key)) { style = 'success'; text = 'Подтверждено'; element.title = `Проверяющий: ${projectConfirmed(key).confirmedBy}`; }
    else if (isManual(key)) { style = 'success'; text = 'Исправлено вручную'; }
    else {
      const presentation = CardPresentation.describe(key, state.snapshot.card);
      text = presentation.label; style = presentation.tone; element.title = presentation.note;
    }
    element.className = `pill ${style}`; element.textContent = text;
  }
  function editableHead(key, label, fallback, headingTag = 'h3') {
    const head = node('div', 'field-card-head editable-head');
    const status = node('span'); status.dataset.reviewStatus = key; status.dataset.originalStatus = fallback;
    setReviewBadge(status, key, fallback);
    const edit = button('Изменить', 'button edit-button', () => {
      if (state.busy) return;
      state.editing.add(key); renderEditableFields();
      document.getElementById(`edit-${key}`)?.focus({preventScroll: true});
    });
    edit.setAttribute('aria-label', `Изменить: ${label}`);
    edit.disabled = !state.review || !owns(state.review.originalValues, key);
    head.append(node(headingTag, 'field-label', label), status, edit);
    return head;
  }
  function editableValue(key, label, omitStaticValue = false) {
    const container = node('div', 'editable-value');
    if (state.editing.has(key)) {
      const input = node('textarea', 'field-editor');
      input.id = `edit-${key}`; input.rows = key.endsWith('.title') || key.endsWith('.organization') ? 4 : 2;
      input.maxLength = 10000; input.value = effectiveValue(key);
      input.setAttribute('aria-label', `Редактирование: ${label}`);
      input.addEventListener('input', () => {
        if (input.value === savedValue(key)) state.drafts.delete(key);
        else state.drafts.set(key, {fieldKey: key, operation: 'SET', value: input.value});
        updateDraftBar();
        document.querySelectorAll('[data-review-status]').forEach(status => {
          if (status.dataset.reviewStatus === key) setReviewBadge(status, key, status.dataset.originalStatus);
        });
      });
      const actions = node('div', 'field-edit-actions');
      actions.append(button('Готово', 'button secondary', () => { state.editing.delete(key); renderEditableFields(); }));
      const cancel = button('Отменить правку поля', 'button quiet', () => {
        state.drafts.delete(key); state.editing.delete(key); renderEditableFields();
      });
      actions.append(cancel); container.append(input, actions);
    } else if (!omitStaticValue) {
      const value = effectiveValue(key);
      container.append(node('p', `field-value${!value ? ' empty' : ''}`,
        value || (isManual(key) ? 'Поле оставлено пустым вручную' : 'Нет единственного извлечённого значения. Сверьте источники или заполните вручную.')));
    }
    if (isManual(key) || state.drafts.has(key)) {
      const original = node('details', 'original-value');
      original.append(node('summary', '', 'Исходное извлечение'), node('p', '', originalValue(key) || 'Единственное значение не определено'));
      container.append(original);
    }
    if (state.drafts.has(key)) container.append(node('p', 'saved-before', `Сейчас сохранено: ${savedValue(key) || 'пустое значение'}`));
    if (isManual(key) || owns(state.review?.values || {}, key)) {
      container.append(button('Вернуть извлечённое значение', 'button quiet reset-field', () => {
        if (state.busy) return;
        if (owns(state.review.values, key)) state.drafts.set(key, {fieldKey: key, operation: 'RESET', value: null});
        else state.drafts.delete(key);
        state.editing.delete(key); renderEditableFields();
      }));
    }
    return container;
  }
  function renderEditableFields() {
    if (!state.snapshot) return;
    renderIdentityFields(); renderParticipants(state.snapshot.card.documents); renderDocuments(state.snapshot.card.documents); showDefense(); renderReviewInfo();
  }
  function updateDraftBar() {
    $('correction-bar').hidden = state.drafts.size === 0;
    $('draft-count').textContent = `Несохранённых полей: ${state.drafts.size}`;
  }
  function fieldDescription(key) {
    if (key.startsWith('identity.')) return labels[key.slice('identity.'.length)] || 'Сведения соискателя';
    for (const doc of state.snapshot.card.documents) {
      const prefix = `review.${doc.id}.`;
      if (key.startsWith(prefix)) return `${kinds[doc.kind]} · ${doc.filename} · стр. ${documentPageRange(doc)} — ${labels[key.slice(prefix.length)]}`;
    }
    for (const doc of state.snapshot.card.documents) for (const person of doc.participants || []) {
      const prefix = `participant.${person.id}.`;
      if (key.startsWith(prefix)) {
        const name = person.fields.name?.values[0]?.value || roles[person.role] || 'Участник';
        return `${name} — ${labels[key.slice(prefix.length)] || 'Поле участника'}`;
      }
    }
    return 'Поле карточки';
  }
  function renderReviewInfo() {
    updateDraftBar();
    $('correction-toolbar').hidden = !state.review;
    $('review-history').hidden = !state.review?.history.length;
    if (!state.review) return;
    $('review-revision').textContent = state.review.revision ? `Сохранённая редакция правок: ${state.review.revision}` : 'Ручных правок пока нет';
    $('review-history-title').textContent = `История правок (${state.review.history.length})`;
    $('review-history-list').replaceChildren();
    state.review.history.slice().reverse().forEach(revision => {
      const item = node('article', 'history-item');
      const time = new Intl.DateTimeFormat('ru-RU', {dateStyle:'short', timeStyle:'short'}).format(new Date(revision.savedAt));
      item.append(node('h3', '', `Редакция ${revision.revision} · ${time}`), node('p', 'muted', revision.inheritedFrom ? 'Автоматический перенос сохранённых правок' : revision.actor === 'LOCAL_USER' ? 'Локальный пользователь (имя не было указано)' : revision.actor));
      if (revision.comment) item.append(node('p', 'history-comment', revision.comment));
      if (revision.inheritedFrom) {
        const origin = node('a', 'text-link', `Исходная карточка · редакция правок ${revision.inheritedFrom.revision}`);
        origin.href = `/?defense=${encodeURIComponent(state.defense.id)}&snapshot=${encodeURIComponent(revision.inheritedFrom.snapshotId)}`;
        origin.target = '_blank'; origin.rel = 'noopener'; item.append(origin);
        if (!revision.changes.length) item.append(node('p', 'muted', 'Новые значения не переносились. Проверка переноса сохранена.'));
      }
      revision.changes.forEach(change => {
        const field = node('div', 'history-field'); field.append(node('strong', '', fieldDescription(change.fieldKey)));
        const old = change.previousOverride === null ? `Извлечение: ${originalValue(change.fieldKey) || 'значение не определено'}` : change.previousOverride || 'Пустое значение';
        const next = change.operation === 'RESET' ? `Возврат к извлечению: ${originalValue(change.fieldKey) || 'значение не определено'}` : change.value || 'Пустое значение';
        field.append(node('p', 'history-before', `Было: ${old}`), node('p', '', `Стало: ${next}`)); item.append(field);
      });
      $('review-history-list').append(item);
    });
  }

  function openSource(doc, evidence) {
    if (state.source?.doc.id !== doc.id) {
      state.pdfRequest++;
      if (state.pdfUrl) URL.revokeObjectURL(state.pdfUrl);
      state.pdfUrl = null; state.pdfDocument = null; $('pdf-image').removeAttribute('src');
    }
    state.source = {doc, evidence};
    $('source-empty').hidden = true; $('source-content').hidden = false;
    $('source-filename').textContent = doc.filename;
    $('source-download').href = originalPath(doc);
    const isDocx = doc.pages.some(p => p.method === 'DOCX_XML_BLOCKS');
    $('source-download').textContent = isDocx ? 'Скачать DOCX ↗' : 'Скачать PDF ↗';
    $('source-pdf-mode').hidden = isDocx;
    document.querySelector('label[for="source-page"]').textContent = isDocx ? 'Фрагмент' : 'Страница';
    $('source-page').replaceChildren();
    doc.pages.forEach(page => {
      const option = node('option', '', page.number); option.value = String(page.number); $('source-page').append(option);
    });
    $('source-page').value = String(evidence.page);
    showSourceText();
    const panel = document.querySelector('.source-panel');
    if (matchMedia('(max-width: 960px)').matches) panel.scrollIntoView({behavior: 'smooth', block: 'start'});
  }
  function sourcePage() { return state.source?.doc.pages.find(page => page.number === Number($('source-page').value)); }
  function showSourceText() {
    $('source-text-mode').classList.add('active'); $('source-text-mode').setAttribute('aria-pressed', 'true');
    $('source-pdf-mode').classList.remove('active'); $('source-pdf-mode').setAttribute('aria-pressed', 'false');
    $('source-text').hidden = false; $('source-pdf').hidden = true;
    const page = sourcePage(); if (!page) return;
    const evidence = state.source.evidence;
    const text = page.text || '';
    const exact = evidence.page === page.number && evidence.end > evidence.start && text.slice(evidence.start, evidence.end) === evidence.quote;
    $('source-text').replaceChildren();
    if (exact) $('source-text').append(document.createTextNode(text.slice(0, evidence.start)), node('mark', '', text.slice(evidence.start, evidence.end)), document.createTextNode(text.slice(evidence.end)));
    else $('source-text').textContent = text || 'Текст этой страницы не прочитан. Откройте оригинал PDF для визуальной проверки.';
    $('source-issue').hidden = !page.issue;
    $('source-issue').textContent = issueText(page.issue || '');
    $('source-method').textContent = `${page.method?.startsWith('OCR_PADDLE_VL:') ? 'Серверное распознавание ' + page.method.slice('OCR_PADDLE_VL:'.length) : methods[page.method] || page.method || 'Способ чтения не указан'} · ${page.method === 'DOCX_XML_BLOCKS' ? 'фрагмент' : 'физическая страница'} ${page.number} · версия ${state.snapshot.version}`;
    $('source-text').scrollTop = 0;
    const mark = $('source-text').querySelector('mark');
    if (mark) $('source-text').scrollTop = Math.max(0, mark.offsetTop - $('source-text').offsetTop - 65);
  }
  async function showSourcePdf() {
    if (!state.source) return;
    $('source-text-mode').classList.remove('active'); $('source-text-mode').setAttribute('aria-pressed', 'false');
    $('source-pdf-mode').classList.add('active'); $('source-pdf-mode').setAttribute('aria-pressed', 'true');
    $('source-text').hidden = true; $('source-pdf').hidden = false;
    const doc = state.source.doc;
    const page = $('source-page').value;
    const key = `${doc.id}:${page}`;
    const requestId = ++state.pdfRequest;
    $('pdf-loading').textContent = 'Открываем страницу оригинала…'; $('pdf-image').hidden = true;
    try {
      if (!state.pdfUrl || state.pdfDocument !== key) {
        const url = `${apiPath()}/${encodeURIComponent(state.snapshot.id)}/documents/${encodeURIComponent(doc.id)}/pages/${encodeURIComponent(page)}/image`;
        const response = await fetch(url);
        if (!response.ok) throw new Error('Не удалось показать страницу PDF. Скачайте оригинал для проверки.');
        const bytes = await response.blob();
        if (requestId !== state.pdfRequest) return;
        if (state.pdfUrl) URL.revokeObjectURL(state.pdfUrl);
        state.pdfUrl = URL.createObjectURL(bytes); state.pdfDocument = key;
      }
      if (requestId !== state.pdfRequest) return;
      $('pdf-image').src = state.pdfUrl;
      $('pdf-image').alt = `${doc.filename} — страница ${page}`;
      await $('pdf-image').decode();
      if (requestId !== state.pdfRequest) return;
      $('pdf-image').hidden = false; $('pdf-loading').textContent = '';
    } catch (error) { if (requestId === state.pdfRequest) $('pdf-loading').textContent = error.message; }
  }
  async function loadLatest() {
    if (state.drafts.size && !confirm('Несохранённые правки будут отменены. Открыть последнюю версию результата?')) return;
    clearMessages();
    state.defense = await request(`/api/v1/defenses/${encodeURIComponent(state.defense.id)}`);
    const snapshot = await request(apiPath(), {allowMissing: true});
    if (snapshot) { await openSnapshot(snapshot); showTab('card'); announce(`Открыта версия ${snapshot.version}. Источники доступны под каждым полем.`); }
    else {
      state.snapshot = null; state.review = null; state.drafts.clear(); state.editing.clear(); renderReviewInfo(); renderFiles(); resetSource(); saveLocation(); showDefense();
      announce('У защиты пока нет сохранённого извлечения. Добавьте PDF.'); showTab('upload');
    }
  }

  $('defense-form').addEventListener('submit', event => {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(event.currentTarget));
    data.applicantName = data.applicantName.trim(); data.councilCode = data.councilCode.trim();
    if (!data.applicantName || !data.councilCode) { showError(new Error('Укажите ФИО соискателя и шифр совета.')); return; }
    clearMessages();
    busy(async () => {
      state.defense = await request('/api/v1/defenses', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(data)});
      state.snapshot = null; state.review = null; state.drafts.clear(); state.editing.clear(); renderReviewInfo(); renderFiles(); showDefense(); saveLocation(); rememberDefense(); showTab('upload');
      announce('Защита создана. Добавьте PDF в разделы: автореферат, диссертация, отзывы и решения совета.');
    });
  });
  $('new-defense').addEventListener('click', () => {
    if (state.busy || ((state.files.length || state.drafts.size) && !confirm('Есть незагруженные PDF или несохранённые правки. Открыть новую защиту?'))) return;
    state.defense = null; state.snapshot = null; state.files = []; resetSource(); clearMessages(); renderFiles(); saveLocation(); renderRecent();
    state.review = null; state.drafts.clear(); state.editing.clear(); renderReviewInfo();
    $('setup-section').hidden = false; $('defense-section').hidden = true;
    $('page-description').textContent = 'Соберите документы и проверьте сведения по источникам.';
    $('version-label').textContent = 'Новая защита'; $('defense-form').reset(); $('applicant-name').focus();
  });
  $('workspace-nav').addEventListener('click', () => { if (!state.busy) { if (state.defense) showTab(state.snapshot ? 'card' : 'upload'); $('main').focus(); } });
  document.querySelectorAll('[data-tab]').forEach(tab => {
    tab.addEventListener('click', () => showTab(tab.dataset.tab));
    tab.addEventListener('keydown', event => {
      if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
      const available = [...document.querySelectorAll('[data-tab]')].filter(item => !item.disabled);
      const index = available.indexOf(tab); let next;
      if (event.key === 'Home') next = 0; else if (event.key === 'End') next = available.length - 1;
      else next = (index + (event.key === 'ArrowRight' ? 1 : -1) + available.length) % available.length;
      event.preventDefault(); showTab(available[next].dataset.tab, true);
    });
  });
  $('pdf-files').addEventListener('change', event => addFiles([...event.target.files]));
  ['dragover', 'dragenter'].forEach(name => $('drop-zone').addEventListener(name, event => { event.preventDefault(); if (!state.busy) $('drop-zone').classList.add('dragging'); }));
  ['dragleave', 'drop'].forEach(name => $('drop-zone').addEventListener(name, event => { event.preventDefault(); $('drop-zone').classList.remove('dragging'); }));
  $('drop-zone').addEventListener('drop', event => addFiles([...event.dataTransfer.files]));
  $('extract-button').addEventListener('click', () => {
    if (!state.files.length || state.busy) return;
    if (state.drafts.size) { showError(new Error('Сначала сохраните или явно отмените ручные исправления карточки, затем добавляйте документы.')); return; }
    clearMessages();
    if (state.job && ['QUEUED','RUNNING'].includes(state.job.state)) { showError(new Error('Предыдущий комплект ещё обрабатывается. Дождитесь результата.')); return; }
    const manifest = {requestKey: crypto.randomUUID(), expectedSnapshotId: state.snapshot?.id || null, documents: []}; const body = new FormData(); const files = new Map(); const ranges = [];
    manifest.retainedDocumentIds = state.snapshot && state.preserveExisting ? state.snapshot.card.documents.filter(d => !state.excludedSavedDocuments.has(d.id)).map(d => d.id) : [];
    if (manifest.retainedDocumentIds.length + state.files.length > 40) { showError(new Error('В новой версии больше 40 документов. Снимите отметки у заменяемых файлов.')); return; }
    for (const item of state.files) {
      if (!item.kind) { showError(new Error(`Выберите тип документа «${item.file.name}».`)); return; }
      const from = item.fromPage === '' ? 1 : Number(item.fromPage);
      const to = item.toPage === '' ? 1000 : Number(item.toPage);
      if (![from, to].every(page => Number.isInteger(page) && page >= 1 && page <= 1000) || from > to) {
        showError(new Error(`«${item.file.name}»: укажите целые страницы от 1 до 1000; начало не должно быть позже конца.`)); return;
      }
      if (reviewKinds.has(item.kind) && ranges.some(range => range.file === item.file && range.kind === item.kind && from <= range.to && to >= range.from)) {
        showError(new Error(`«${item.file.name}»: страницы отдельных отзывов пересекаются. Укажите отдельный диапазон для каждого отзыва.`)); return;
      }
      ranges.push({file: item.file, kind: item.kind, from, to});
      if (!files.has(item.file)) { files.set(item.file, files.size); body.append('files', item.file); }
      manifest.documents.push({fileIndex: files.get(item.file), kind: item.kind, fromPage: from, toPage: to});
    }
    body.append('manifest', new Blob([JSON.stringify(manifest)], {type: 'application/json'}));
    $('processing').hidden = false;
    busy(async () => {
      try {
        const job = await request(jobPath(), {method: 'POST', body});
        state.job = job; state.files = []; renderFiles();
        try { localStorage.setItem(jobKey(), job.id); } catch { /* The job still runs on the server. */ }
        announce('Комплект сохранён. Обработка выполняется в фоне; страницу можно закрыть.');
        setTimeout(() => monitorJob(job.id), 500);
      } finally { $('processing').hidden = !state.job; }
    });
  });
  $('load-latest').addEventListener('click', () => busy(loadLatest));
  $('preserve-existing').addEventListener('change', () => { if (state.busy) return; state.preserveExisting = $('preserve-existing').checked; renderFiles(); });
  $('save-corrections').addEventListener('click', () => {
    if (!state.review || !state.drafts.size || state.busy) return;
    clearMessages();
    const actor = $('correction-actor').value.trim();
    if (!actor) { showError(new Error('Укажите имя проверяющего для истории правок.')); $('correction-actor').focus(); return; }
    const payload = {expectedRevision: state.review.revision, changes: [...state.drafts.values()], comment: $('correction-comment').value, actor};
    busy(async () => {
      const result = await request(correctionsPath(), {method:'PUT', headers:{'Content-Type':'application/json'}, body:JSON.stringify(payload)});
      state.review = result; state.drafts.clear(); state.editing.clear(); $('correction-comment').value = '';
      renderEditableFields(); announce(`Изменения сохранены. Редакция правок ${result.revision}. Исходное извлечение сохранено отдельно.`);
    });
  });
  $('discard-corrections').addEventListener('click', () => {
    if (state.busy || !confirm('Отменить все несохранённые правки? Сохранённые значения останутся.')) return;
    state.drafts.clear(); state.editing.clear(); $('correction-comment').value = ''; renderEditableFields(); clearMessages();
  });
  $('refresh-corrections').addEventListener('click', () => busy(async () => {
    clearMessages();
    const review = await request(correctionsPath());
    state.review = review;
    // Keep only changes that still differ. Never silently resubmit after a conflict.
    for (const [key, draft] of state.drafts) {
      if ((draft.operation === 'SET' && owns(review.values, key) && review.values[key] === draft.value)
          || (draft.operation === 'RESET' && !owns(review.values, key))) state.drafts.delete(key);
    }
    renderEditableFields();
    announce(state.drafts.size ? 'Загружены сохранённые правки. Ваш черновик остаётся на странице; сравните его со строками «Сейчас сохранено» перед сохранением.' : 'Сохранённые правки обновлены.');
  }));
  const reanalyze=document.createElement('button');reanalyze.type='button';reanalyze.className='button quiet';reanalyze.textContent='Обновить извлечение';reanalyze.title='Создать новую карточку из сохранённого текста без повторного OCR';
  const extractionActions=node('div','field-sources');extractionActions.append(reanalyze);$('download-json').parentElement.after(extractionActions);
  reanalyze.addEventListener('click',()=>busy(async()=>{
    if(!state.snapshot)throw new Error('Сначала загрузите документы.');
    if(state.drafts.size)throw new Error('Сначала сохраните или отмените несохранённые правки.');
    if(!confirm('Создать новую карточку по сохранённому тексту? Правки основных полей и отзывов сохранятся. Правки участников переносятся только для неизменённых записей. Новую версию необходимо перепроверить; прежняя останется в истории.'))return;
    const result=await request(`${apiPath()}/${state.snapshot.id}/reanalyze`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({requestKey:crypto.randomUUID()})});
    await openSnapshot(result);announce('Создана новая карточка с переносом ручных правок. Перепроверьте источники и участников: изменившиеся записи участников доступны в истории прежней версии.');
  }));
  $('copy-link').addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(location.href); announce('Ссылка на текущую карточку скопирована. Она работает, пока данные доступны на этом сервере.'); }
    catch { announce(`Скопируйте адрес из строки браузера: ${location.href}`); }
  });
  $('download-json').addEventListener('click', () => {
    if (!state.snapshot) return;
    const result = {...state.snapshot, corrections: state.review, unsavedChanges: [...state.drafts.values()]};
    const url = URL.createObjectURL(new Blob([JSON.stringify(result, null, 2)], {type: 'application/json'}));
    const link = node('a'); link.href = url; link.download = `defense-${state.defense.id}-v${state.snapshot.version}.json`;
    document.body.append(link); link.click(); link.remove(); setTimeout(() => URL.revokeObjectURL(url), 1000);
  });
  $('source-page').addEventListener('change', () => { const pdf = !$('source-pdf').hidden; showSourceText(); if (pdf) showSourcePdf(); });
  $('source-text-mode').addEventListener('click', showSourceText);
  $('source-pdf-mode').addEventListener('click', showSourcePdf);
  window.addEventListener('beforeunload', event => {
    if (state.busy || state.files.length || state.drafts.size) { event.preventDefault(); event.returnValue = ''; }
  });

  async function init() {
    const actorLabel = node('label', '', 'Проверяющий (имя указывается вручную)'); actorLabel.htmlFor = 'correction-actor';
    const actorInput = node('input'); actorInput.id = 'correction-actor'; actorInput.maxLength = 200; actorInput.placeholder = 'ФИО проверяющего';
    const commentLabel = document.querySelector('label[for="correction-comment"]');
    $('correction-bar').insertBefore(actorLabel, commentLabel); $('correction-bar').insertBefore(actorInput, commentLabel);
    try { actorInput.value = localStorage.getItem('dissertation.local-reviewer') || ''; } catch { /* Optional local preference. */ }
    actorInput.addEventListener('input', () => { try { localStorage.setItem('dissertation.local-reviewer', actorInput.value); } catch { /* Saving to the server remains available. */ } });
    try {
      const saved = JSON.parse(localStorage.getItem(recentKey) || '[]');
      if (Array.isArray(saved)) state.recent = saved.filter(item => item && uuid.test(item.id) && typeof item.name === 'string').slice(0, 7);
    } catch { state.recent = []; }
    initializeUploadSlots(); renderFiles(); renderRecent(); loadArchive();
    const params = new URL(location.href).searchParams;
    const defenseId = params.get('defense'); const snapshotId = params.get('snapshot');
    if (!defenseId) return;
    if (!uuid.test(defenseId) || (snapshotId && !uuid.test(snapshotId))) { showError(new Error('Ссылка содержит некорректный идентификатор защиты или версии.')); return; }
    await busy(async () => {
      state.defense = await request(`/api/v1/defenses/${encodeURIComponent(defenseId)}`);
      showDefense(); rememberDefense();
      const snapshot = await request(`${apiPath()}${snapshotId ? `/${encodeURIComponent(snapshotId)}` : ''}`, {allowMissing: !snapshotId});
      if (snapshot) { await openSnapshot(snapshot); showTab('card'); }
      else { showTab('upload'); saveLocation(); }
      resumeJob();
    });
  }
  init();
})();
