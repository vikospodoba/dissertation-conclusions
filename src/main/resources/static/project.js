'use strict';
(() => {
  const $ = id => document.getElementById(id);
  const params = new URLSearchParams(location.search);
  const defenseId = params.get('defense'); let snapshotId = params.get('snapshot');
  const base = `/api/v1/defenses/${encodeURIComponent(defenseId)}/conclusion-project`;
  const draftKey = `dissertation.project-draft.${defenseId}`;
  const statuses = {DRAFT:'Черновик', PROJECT_CHECKED:'Проект проверен', ACCEPTED:'Принятый текст зафиксирован', FORMALIZED:'Заключение оформлено', NEGATIVE_VOTE:'Отрицательный результат зафиксирован'};
  const resultNames = {PASS:'Выполнено', FAIL:'Не выполнено', BLOCK:'Нужно исправить', INSUFFICIENT_DATA:'Недостаточно данных', NOT_APPLICABLE:'Не применимо', FOUND:'Найдено', REQUIRES_REVIEW:'Проверить вручную', POSITIVE:'Положительный результат', NEGATIVE:'Отрицательный результат', INVALID:'Ошибка арифметики', NO_QUORUM:'Нет кворума'};
  let project = null, dirty = false, pending = false, view = 'facts', timer, findings = [], transcriptReport = null;
  let synthesisJobs=[], synthesisDetail=null, synthesisTimer, selectedSynthesis='';
  let mappingSuggestionReport=null, selectedPassportDocumentId='';
  let registryEntries=[], templateEntries=[];
  const synthesisNames={QUEUED:'Ожидает обработки',RUNNING:'Модель готовит и проверяет текст',READY:'Черновик готов к просмотру',NEEDS_SOURCES:'Черновик: нужно проверить источники',REJECTED:'Результат не прошёл проверки',STALE:'Исходная редакция изменилась',FAILED:'Сбой генерации',APPLIED:'Текст перенесён в проект'};
  const synthesisPendingKey=`dissertation.semantic-pending.${defenseId}`;
  const el = (tag, text, className) => { const n = document.createElement(tag); if (text !== undefined) n.textContent = text; if (className) n.className = className; return n; };
  function btn(text, action, style='button secondary') { const n = el('button', text, style); n.type='button'; n.addEventListener('click', action); return n; }
  function message(text, error=false) { const n = $(error?'project-error':'project-notice'); n.textContent=text; n.hidden=!text; }
  function frozen() { return project && ['ACCEPTED','FORMALIZED','NEGATIVE_VOTE'].includes(project.status); }
  function actor() { const value=$('project-actor').value.trim(); if (!value) throw new Error('Укажите ФИО проверяющего.'); return value; }
  async function api(path='', method='GET', data) {
    let response;
    try { response=await fetch(base+path, {method, cache:'no-store', headers:{Accept:'application/json',...(data===undefined?{}:{'Content-Type':'application/json'})}, ...(data===undefined?{}:{body:JSON.stringify(data)})}); }
    catch { throw new Error('Нет связи с Java-приложением. Несохранённый текст остаётся в этом браузере.'); }
    if (response.status===404 && method==='GET' && !path) return null;
    const body=await response.json();
    if (!response.ok) throw new Error(body.detail || `Ошибка ${response.status}`);
    return body;
  }
  async function action(fn) {
    if (pending) return;
    pending=true; clearTimeout(timer); message('',true); controls();
    document.querySelectorAll('#project-content input, #project-content textarea, #project-content select, #project-actor, #project-reason').forEach(n=>{n.dataset.requestDisabled=String(n.disabled);n.disabled=true;});
    try { await fn(); } catch (error) { message(error.message,true); }
    finally { pending=false;document.querySelectorAll('[data-request-disabled]').forEach(n=>{n.disabled=n.dataset.requestDisabled==='true';delete n.dataset.requestDisabled;});controls(); }
  }
  function persistDraft() {
    if (!project || !dirty) return;
    try { localStorage.setItem(draftKey,JSON.stringify({baseVersion:project.version,project})); } catch { message('Не удалось сохранить резервный черновик в браузере. Сохраните изменения на сервер.',true); }
  }
  function changed(meeting=false) {
    if (frozen()) return;
    dirty=true; persistDraft(); controls();
    if (meeting) { clearTimeout(timer); timer=setTimeout(() => { if (!pending && dirty && $('project-actor').value.trim()) action(async () => { await save(false); message('Изменения заседания сохранены.'); }); },1800); }
  }
  function controls() {
    $('save-project').disabled=pending || !project || !dirty || frozen();
    const preview=$('semantic-preview-docx');if(preview)preview.disabled=pending||dirty||!project||!!frozen();
    $('generate-project').disabled=pending || frozen();
    $('generate-project').textContent=project?'Обновить основания из карточки':'Создать проект из карточки';
    for (const id of ['mark-checked','accept-project','record-negative','add-publication','add-mapping','add-member']) $(id).disabled=pending || !project || frozen();
    $('reopen-project').disabled=pending || !frozen();
    $('compare-transcript').disabled=pending || !['ACCEPTED','FORMALIZED'].includes(project?.status);
    $('formalize-project').disabled=pending || project?.status!=='ACCEPTED';
    $('save-offline-accepted').disabled=pending || !project || !!frozen();
    $('offline-document').disabled=pending || !project || !!frozen();
    $('offline-confirmed').disabled=pending || !project || !!frozen();
    document.querySelectorAll('#template-panel input, #template-panel select, #template-panel button').forEach(n=>{n.disabled=pending||!project||!!frozen();});
    document.querySelectorAll('#registry-panel select, #registry-panel button').forEach(n=>{n.disabled=pending||!project||!!frozen();});
    document.querySelectorAll('[data-claim-edit]').forEach(n=>{n.disabled=pending||!!frozen();});
    const synthesisApply=$('apply-synthesis');if(synthesisApply)synthesisApply.disabled=pending||!!frozen()||dirty||synthesisDetail?.job.expectedVersion!==project?.version;
    $('project-meta').textContent=project ? `${statuses[project.status] || project.status} · редакция ${project.version} · ${new Date(project.savedAt).toLocaleString('ru-RU')}${dirty?' · есть несохранённые изменения':''}` : 'Проект ещё не создан. Сначала подготовьте его из карточки.';
  }
  function input(label, value, change, opts={}) {
    const wrap=el('label',label), n=el(opts.rows?'textarea':'input');
    if (opts.rows) n.rows=opts.rows; else n.type=opts.type || 'text';
    if (opts.type==='number') { n.min='0'; n.max='1000'; n.step='1'; }
    n.value=value??''; n.disabled=!!frozen(); if (opts.max) n.maxLength=opts.max;
    n.addEventListener('input',()=>change(opts.type==='number' ? (n.value===''?null:Number(n.value)) : n.value));
    wrap.append(n); return wrap;
  }
  function check(label, value, change) {
    const wrap=el('label',undefined,'confirm-row'), n=el('input'); n.type='checkbox'; n.checked=!!value; n.disabled=!!frozen();
    n.addEventListener('change',()=>change(n.checked)); wrap.append(n,el('span',label)); return wrap;
  }
  function factSelect(value, change) {
    const select=el('select'); select.append(new Option('Выберите поле-источник',''));
    project.facts.filter(f=>f.value.trim()).forEach(f=>select.append(new Option(`${f.confirmed?'✓ ':''}${f.label}`,f.key)));
    select.value=value||''; select.disabled=!!frozen(); select.addEventListener('change',()=>change(select.value)); return select;
  }
  function source(source) {
    $('evidence-empty').hidden=true; $('evidence-content').hidden=false;
    const isDocx=source.method==='DOCX_XML_BLOCKS';
    $('evidence-file').textContent=`${source.filename} · ${isDocx?'фрагмент (без физической пагинации)':'страница'} ${source.page}`;
    $('evidence-quote').textContent=source.quote;
    $('evidence-method').textContent=`${source.method} · карточка ${source.snapshotId} · SHA-256 ${source.sha256}`;
    const path=`/api/v1/defenses/${defenseId}/document-extractions/${source.snapshotId}/documents/${encodeURIComponent(source.documentId)}`;
    $('evidence-original').href=path+'/original'; $('evidence-original').textContent=isDocx?'Открыть оригинал DOCX ↗':'Открыть оригинал PDF ↗';
    if (!isDocx) $('evidence-image').src=path+`/pages/${source.page}/image`;
    $('evidence-image').onerror=()=> { $('evidence-image').hidden=true; message('Предпросмотр страницы недоступен. Откройте оригинал.',true); };
    $('evidence-image').hidden=isDocx;
    if (innerWidth<800) $('evidence-file').scrollIntoView({behavior:'smooth'});
  }
  function renderFacts() {
    const list=$('facts-list'); list.replaceChildren();
    const search=$('fact-search').value.toLocaleLowerCase('ru');
    project.facts.filter(f=>`${f.label} ${f.value}`.toLocaleLowerCase('ru').includes(search)).forEach(f=> {
      const card=el('article',undefined,`project-record${f.confirmed?' confirmed':''}`); card.id=`fact-${f.key}`;
      card.append(el('h3',f.label));
      card.append(input('Значение',f.value,value=>{f.value=value;f.manual=true;f.confirmed=false;changed();},{rows:Math.min(7,Math.max(2,Math.ceil(f.value.length/100))),max:100000}));
      if (f.manual && f.value!==f.inputValue) card.append(el('p',`В карточке: ${f.inputValue || 'не найдено'}. Ручное значение сохранено отдельно.`,'project-input-note'));
      if (!f.value && f.sources.length > 1) {
        card.append(el('p','Есть варианты в источниках. Сверьте цитаты и внесите выбранное значение; исходные варианты сохранятся.','project-input-note'));
        f.sources.forEach(s => card.append(el('blockquote',s.quote)));
      }
      const confirm=check('Сверено с источником / внесено проверяющим',f.confirmed,value=>{f.confirmed=value;changed();card.classList.toggle('confirmed',value);});
      confirm.querySelector('input').addEventListener('focus',()=>{}); card.append(confirm);
      card.querySelector('textarea').addEventListener('input',()=>{confirm.querySelector('input').checked=false;card.classList.remove('confirmed');});
      if (f.confirmedBy) card.append(el('p',`${f.confirmedBy}, ${new Date(f.confirmedAt).toLocaleString('ru-RU')}`,'confirmed-note'));
      const links=el('div',undefined,'source-links');
      f.sources.forEach(s=>links.append(btn(`${s.filename} · ${s.method==='DOCX_XML_BLOCKS'?'фрагмент':'с.'} ${s.page}`,()=>source(s),'button quiet')));
      if (!f.sources.length) links.append(el('span',f.manual?'Ручной ввод. Автор и время фиксируются при сохранении.':'Значение или источник не найдены.','muted'));
      card.append(links); list.append(card);
    });
  }
  function renderSections() {
    const list=$('sections-list'); list.replaceChildren();
    project.sections.forEach(s=> {
      s.claims ||= [];
      const card=el('article',undefined,'project-record'); card.id=`section-${s.id}`; card.append(el('h3',s.title));
      card.append(input('Текст раздела',s.text,value=>{s.text=value;s.manual=true;s.confirmed=false;changed();},{rows:10,max:200000}));
      const c=check('Текст, смысл и основания проверены',s.confirmed,value=>{s.confirmed=value;changed();}); card.append(c);
      card.querySelector('textarea').classList.add('long-text');card.querySelector('textarea').addEventListener('input',()=>{c.querySelector('input').checked=false;});
      card.append(el('p',s.manual?'Ручная редакция сохранится при обновлении оснований.':s.claims?.some(c=>c.origin==='MODEL_SYNTHESIS')?'Черновик модели по источникам. Требуется редакторская проверка.':'Исходный блок из карточки. Требуется редакторская проверка.','muted'));
      const tags=el('div',undefined,'basis-tags');
      s.bases.forEach(key=> {const fact=project.facts.find(f=>f.key===key);const tag=btn(`${fact?.confirmed?'✓ ':''}${fact?.label || key} ×`,()=>{if(frozen()||pending)return;s.bases=s.bases.filter(k=>k!==key);s.claims.forEach(claim=>{claim.bases=claim.bases.filter(b=>b.factKey!==key);claim.confirmed=false;});s.manual=true;s.confirmed=false;changed();renderSections();},'');tags.append(tag);});
      const add=el('div',undefined,'basis-row'); let selected='';
      add.append(factSelect('',v=>{selected=v;}),btn('Связать',()=>{if(frozen()||!selected||s.bases.includes(selected))return;s.bases.push(selected);s.manual=true;s.confirmed=false;changed();renderSections();}));
      card.append(el('p','Поля-основания (нажмите ×, чтобы убрать связь):','muted'),tags,add);
      if(s.id!=='evaluation') {
        const actions=el('div',undefined,'project-actions');
        const split=btn('Разметить текущий текст',()=>action(async()=>{
          if(s.claims.length&&!confirm('Заново разбить текст? Текущие отметки и связи утверждений будут сняты. Сохранённые редакции останутся в истории.'))return;
          const parts=await api('/segment-text','POST',{text:s.text});
          s.claims=parts.map(text=>({id:crypto.randomUUID(),text,origin:'MANUAL',confirmed:false,bases:s.bases.map(factKey=>({factKey})),actor:'',savedAt:null,generatorVersion:'manual-1'}));
          s.text=parts.join('\n\n');s.manual=true;s.confirmed=false;changed();renderSections();
          message('Текст разбит на фрагменты. Уточните границы утверждений, выберите основания и проверьте смысл каждого.');
        })); split.dataset.claimEdit='true';actions.append(split);
        if(s.id!=='identity') {
          const prepare=btn('Собрать из подтверждённых фрагментов',()=>action(async()=>{
            actor();let replaceManual=false;
            if(s.manual) {replaceManual=confirm('Заменить ручной текст раздела выдержками из подтверждённых источников? Текущие правки сначала сохранятся отдельной редакцией.');if(!replaceManual)return;}
            await save();const current=project.sections.find(section=>section.id===s.id);
            project=await api(`/sections/${encodeURIComponent(s.id)}/prepare`,'POST',{expectedVersion:project.version,actor:actor(),reason:$('project-reason').value.trim()||`Сборка раздела: ${current.title}`,replaceManual});
            dirty=false;render();message('Раздел собран из подтверждённых цитируемых фрагментов. Проверьте каждое утверждение.');
          }));prepare.dataset.claimEdit='true';actions.append(prepare);
          const generate=btn('Сгенерировать текст по источникам',()=>action(async()=>{
            actor();await save();
            const request={requestKey:crypto.randomUUID(),sectionId:s.id,expectedVersion:project.version,actor:actor(),reason:$('project-reason').value.trim()||`Смысловая генерация: ${s.title}`};
            try{localStorage.setItem(synthesisPendingKey,JSON.stringify(request));}catch{}
            const job=await api('/semantic-jobs','POST',request);try{localStorage.removeItem(synthesisPendingKey);}catch{}
            selectedSynthesis=job.id;await loadSynthesis();$('synthesis-panel').open=true;$('synthesis-panel').scrollIntoView({behavior:'smooth',block:'start'});
            message('Генерация запущена в фоне. Страницу можно закрыть: задание и результат сохраняются. Текст раздела пока не меняется.');
          }));generate.dataset.claimEdit='true';actions.append(generate);
        }
        card.append(el('h4',`Утверждения и основания · ${s.claims.filter(claim=>claim.confirmed).length}/${s.claims.length} проверено`),
          el('p','Каждое утверждение проверяется отдельно. Наличие ссылки не доказывает смысловую связь: её подтверждает проверяющий. Изменения утверждений обновляют текст раздела.','muted'),actions);
        renderClaims(s,card,c);
      }
      list.append(card);
    });
  }
  function renderClaims(s,card,sectionConfirm) {
    const mark=(claim,textChanged=true)=>{
      if(textChanged){claim.origin='MANUAL';claim.confirmed=false;s.text=s.claims.map(c=>c.text).join('\n\n');card.querySelector('textarea').value=s.text;}
      s.manual=true;s.confirmed=false;sectionConfirm.querySelector('input').checked=false;changed();
    };
    s.claims.forEach((claim,index)=>{
      const item=el('div',undefined,`claim-record${claim.confirmed?' confirmed':''}`);item.id=`claim-${claim.id}`;
      item.append(el('h4',`Утверждение ${index+1}`),el('p',claim.origin==='SOURCE_EXTRACT'?'Выдержка из источника':claim.origin==='MODEL_SYNTHESIS'?'Сформировано локальной моделью':'Ручной текст','claim-origin'));
      const confirm=check('Смысл утверждения следует из указанных оснований',claim.confirmed,v=>{claim.confirmed=v;mark(claim,false);item.classList.toggle('confirmed',v);});
      item.append(input('Текст утверждения',claim.text,v=>{claim.text=v;mark(claim);confirm.querySelector('input').checked=false;item.classList.remove('confirmed');},{rows:3,max:200000}),confirm);
      if(claim.actor&&claim.savedAt)item.append(el('p',`${claim.actor} · ${new Date(claim.savedAt).toLocaleString('ru-RU')}`,'confirmed-note'));
      if(!claim.bases.length)item.append(el('p','Основание не указано.','claim-warning'));
      claim.bases.forEach((basis,bi)=>{
        const fact=project.facts.find(f=>f.key===basis.factKey),block=el('div',undefined,'claim-basis');
        block.append(el('strong',`${fact?.confirmed?'✓ ':''}${fact?.label||basis.factKey}`));
        block.append(el('p',basis.value===undefined?'Основание закрепится при сохранении.':`Значение при разметке: ${basis.value}`,'claim-basis-value'));
        if(fact&&basis.value!==undefined&&(basis.value!==fact.value||basis.fingerprint!==fact.fingerprint))block.append(el('p','Основание изменилось. Сверьте утверждение и подтвердите заново.','claim-warning'));
        const links=el('div',undefined,'source-links');(basis.sources||fact?.sources||[]).forEach(src=>links.append(btn(`${src.filename} · ${src.method==='DOCX_XML_BLOCKS'?'фрагмент':'с.'} ${src.page}`,()=>source(src),'button quiet')));block.append(links);
        const remove=btn('Убрать основание',()=>{if(frozen()||pending)return;claim.bases.splice(bi,1);claim.confirmed=false;mark(claim,false);renderSections();},'button quiet');remove.dataset.claimEdit='true';block.append(remove);item.append(block);
      });
      let selected='';const row=el('div',undefined,'basis-row');
      const add=btn('Добавить основание',()=>{if(frozen()||pending||!selected||claim.bases.some(b=>b.factKey===selected))return;claim.bases.push({factKey:selected});if(!s.bases.includes(selected))s.bases.push(selected);claim.confirmed=false;mark(claim,false);renderSections();});add.dataset.claimEdit='true';row.append(factSelect('',v=>selected=v),add);item.append(row);
      const remove=btn('Удалить утверждение',()=>{if(frozen()||pending)return;s.claims.splice(index,1);mark(claim);renderSections();},'button quiet');remove.dataset.claimEdit='true';item.append(remove);card.append(item);
    });
    const add=btn('Добавить утверждение',()=>{if(frozen()||pending)return;s.claims.push({id:crypto.randomUUID(),text:'',origin:'MANUAL',confirmed:false,bases:[]});s.confirmed=false;changed();renderSections();});add.dataset.claimEdit='true';card.append(add);
  }
  function renderPublications() {
    const list=$('publications-list');list.replaceChildren();
    const policy=project.policy;
    policy.publicationRules??=[];
    const publicationChanged=()=>{policy.publicationListComplete=false;changed();const complete=$('publication-list-complete');if(complete)complete.checked=false;};
    const categories=[...new Set(['QUALIFYING','OTHER',...policy.publicationRules.flatMap(r=>r.categories),...project.publications.map(p=>p.category)])];
    project.publications.forEach((p,index)=> {
      const card=el('article',undefined,'project-record'); card.append(el('h3',`Публикация ${index+1}`),input('Библиографическая запись',p.citation,v=>{p.citation=v;p.verified=false;publicationChanged();},{rows:3,max:10000}));
      const select=el('select');categories.forEach(c=>select.append(new Option(c==='QUALIFYING'?'Учитываемая публикация (QUALIFYING)':c==='OTHER'?'Прочая публикация (OTHER)':c,c)));select.value=p.category;select.disabled=!!frozen();select.addEventListener('change',()=>{p.category=select.value;p.verified=false;publicationChanged();});const categoryLabel=el('label','Категория по согласованной таблице');categoryLabel.append(select);card.append(categoryLabel);
      card.append(el('p','Источник в карточке','muted'),factSelect(p.sourceKey,v=>{p.sourceKey=v;p.verified=false;publicationChanged();}),check('Запись и категория сверены',p.verified,v=>{p.verified=v;publicationChanged();}),btn('Убрать',()=>{if(frozen())return;project.publications.splice(index,1);publicationChanged();renderPublications();},'button quiet'));list.append(card);
    });
    const complete=check('Полный список публикаций для проверки внесён и сверен',policy.publicationListComplete,v=>{policy.publicationListComplete=v;changed();});complete.querySelector('input').id='publication-list-complete';list.append(complete);
    renderMappings();
    renderPolicy();
  }
  function mappingFactSelect(value,pattern,change) {
    const select=el('select');select.disabled=!!frozen();select.append(new Option('Выберите поле-источник',''));
    project.facts.filter(f=>pattern.test(f.key())&&f.value.trim()).forEach(f=>select.append(new Option(`${f.confirmed?'✓ ':''}${f.label} · ${f.value.slice(0,100)}`,f.key)));
    if(value&&!Array.from(select.options).some(o=>o.value===value))select.append(new Option(`Прежний источник: ${value}`,value));
    select.value=value||'';select.addEventListener('change',()=>change(select.value));return select;
  }
  function mappingSources(card,label,key) {
    const fact=project.facts.find(f=>f.key===key);card.append(el('p',`${label}: ${fact?(fact.confirmed?'поле подтверждено':'подтвердите поле во вкладке «Проверка полей»'):'источник не выбран'}`,'muted'));
    const links=el('div',undefined,'source-links');(fact?.sources||[]).forEach(s=>links.append(btn(`${s.filename} · с. ${s.page}`,()=>source(s),'button quiet')));card.append(links);
  }
  function renderMappings() {
    const mappings=$('mappings-list');mappings.replaceChildren();
    project.specialtyMappings.forEach((m,index)=>{
      const card=el('article',undefined,'project-record');card.append(el('h3',`Связь ${index+1}`),input('Положение: точная выдержка из выбранного поля',m.statement,v=>{m.statement=v;m.confirmed=false;changed();card.querySelector('input[type=checkbox]').checked=false;},{rows:3,max:10000}),el('p','Поле с положениями на защиту','muted'),mappingFactSelect(m.sourceKey,/^document\.[^.]+\.propositions$/,key=>{const f=project.facts.find(f=>f.key===key);m.sourceKey=key;m.sourceValue=f?.value||'';m.sourceFingerprint=f?.fingerprint||'';m.statement=f?.value||'';m.confirmed=false;changed();renderMappings();}));
      mappingSources(card,'Основание положения',m.sourceKey);
      card.append(el('p','Пункт загруженного паспорта','muted'),mappingFactSelect(m.passportSourceKey,/^document\.[^.]+\.passportPoint\./,key=>{const f=project.facts.find(f=>f.key===key);m.passportSourceKey=key;m.passportPoint=f?.value||'';m.passportFingerprint=f?.fingerprint||'';m.confirmed=false;changed();renderMappings();}),el('blockquote',m.passportPoint||'Пункт не выбран'));
      mappingSources(card,'Основание пункта паспорта',m.passportSourceKey);
      card.append(check('Проверил смысловую связь положения с выбранным пунктом паспорта',m.confirmed,v=>{m.confirmed=v;changed();}),btn('Убрать строку',()=>{if(frozen()||pending)return;project.specialtyMappings.splice(index,1);changed();renderMappings();},'button quiet'));mappings.append(card);
    });
    renderMappingTools();
  }
  function renderMappingTools() {
    const panel=$('passport-matching');panel.replaceChildren();
    panel.append(el('h3','Предварительный подбор пунктов паспорта'),el('p','Добавьте паспорт в «Дополнительные документы» карточки в режиме дополнения комплекта и обновите основания проекта. Прежние файлы загружать заново не требуется. Подбор ищет общие термины; смысловую связь проверяет человек.','muted'));
    const passports=project.facts.filter(f=>f.key.endsWith('.passportSpecialty'));
    const select=el('select');select.disabled=!!frozen();select.append(new Option('Выберите загруженный паспорт',''));
    passports.forEach(f=>select.append(new Option(f.value||f.label,f.key.split('.')[1])));
    if(!selectedPassportDocumentId&&passports.length===1)selectedPassportDocumentId=passports[0].key.split('.')[1];
    select.value=selectedPassportDocumentId;select.addEventListener('change',()=>{selectedPassportDocumentId=select.value;mappingSuggestionReport=null;renderMappingTools();});
    const label=el('label','Паспорт научной специальности');label.append(select);panel.append(label);
    const propose=btn('Предложить связи',()=>action(async()=>{if(dirty)throw new Error('Сначала сохраните изменения.');if(!selectedPassportDocumentId)throw new Error('Выберите загруженный паспорт.');mappingSuggestionReport=await api(`/mapping-suggestions?expectedVersion=${project.version}&passportDocumentId=${encodeURIComponent(selectedPassportDocumentId)}`);renderMappingTools();}));propose.disabled=!!frozen()||!passports.length;panel.append(propose);
    const report=mappingSuggestionReport;if(!report||report.projectVersion!==project.version)return;
    report.findings.forEach(f=>panel.append(el('p',f.message,'muted')));
    if(report.unmatchedSourceKeys.length)panel.append(el('p','Для части положений совпадений терминов недостаточно. Это не означает несоответствия специальности; заполните связи вручную.','muted'));
    if(report.unmatchedStatements.length){const missing=el('details');missing.append(el('summary',`Без предложенной связи: ${report.unmatchedStatements.length}`));report.unmatchedStatements.forEach(s=>{missing.append(el('p',s.statement));s.sources.forEach(src=>missing.append(btn(`${src.filename} · с. ${src.page}`,()=>source(src),'button quiet')));});panel.append(missing);}
    report.suggestions.forEach(s=>{const card=el('article',undefined,'project-record');card.append(el('strong','Предложение для проверки'),el('p',s.mapping.statement),el('blockquote',s.mapping.passportPoint),el('p',`Общие термины: ${s.sharedTerms.join(', ')}`,'muted'));
      for(const [label,sources] of [['Положение',s.statementSources],['Паспорт',s.passportSources]]){card.append(el('p',label,'muted'));sources.forEach(src=>card.append(btn(`${src.filename} · с. ${src.page}`,()=>source(src),'button quiet')));}
      const add=btn('Добавить связь для проверки',()=>{if(frozen()||pending)return;const m=s.mapping;if(project.specialtyMappings.some(x=>x.sourceKey===m.sourceKey&&x.passportSourceKey===m.passportSourceKey&&x.statement===m.statement)){message('Эта связь уже добавлена.');return;}const a=project.facts.find(f=>f.key===m.sourceKey),b=project.facts.find(f=>f.key===m.passportSourceKey);if(a?.value!==m.sourceValue||b?.value!==m.passportPoint){message('Основания изменились. Сохраните изменения и выполните подбор заново.',true);return;}project.specialtyMappings.push(structuredClone(m));changed();renderMappings();});add.disabled=!!frozen();card.append(add);panel.append(card);
    });
    panel.append(btn('Скачать предложения JSON',()=>download(report,`mapping-suggestions-${defenseId}-v${report.projectVersion}.json`),'button quiet'));
  }
  function renderPolicy() {
    const p=project.policy, policy=$('policy-fields');policy.replaceChildren();
    p.publicationRules??=[];
    const mark=()=>{p.confirmed=false;changed();const confirmation=$('policy-confirmation');if(confirmation)confirmation.checked=false;};
    if(!p.publicationRules.length)policy.append(input('Один минимум для категории QUALIFYING (если таблица правил ещё не задана)',p.minimumPublications,v=>{p.minimumPublications=v;mark();},{type:'number'}));
    p.publicationRules.forEach((r,index)=>{
      const card=el('article',undefined,'project-record');card.append(el('h3',`Правило ${index+1}`),input('Название',r.label,v=>{r.label=v;mark();},{max:300}),input('Категории через запятую, например QUALIFYING, JOURNAL',r.categories.join(', '),v=>{r.categories=v.split(',').map(c=>c.trim()).filter(Boolean);mark();},{max:2100}),input('Минимум (пусто, если не согласован)',r.minimum,v=>{r.minimum=v;mark();},{type:'number'}));
      const label=el('label','Применимость к этой защите'),select=el('select');select.append(new Option('Ещё не определена','UNKNOWN'),new Option('Применяется','APPLIES'),new Option('Не применяется','NOT_APPLICABLE'));select.value=r.applicability;select.disabled=!!frozen();select.addEventListener('change',()=>{r.applicability=select.value;mark();});label.append(select);card.append(label,input('Почему правило применяется или не применяется: степень, специальность, дата',r.applicabilityReason,v=>{r.applicabilityReason=v;mark();},{rows:2,max:4000}),input('Документ и редакция, пункт таблицы требований',r.basis,v=>{r.basis=v;mark();},{rows:2,max:4000}),el('small',`Идентификатор: ${r.id}`),btn('Удалить правило',()=>{if(frozen())return;p.publicationRules.splice(index,1);mark();renderPublications();},'button quiet'));policy.append(card);
    });
    const add=btn('Добавить правило публикаций',()=>{if(frozen())return;p.publicationRules.push({id:crypto.randomUUID(),label:'',categories:['QUALIFYING'],minimum:null,applicability:'UNKNOWN',applicabilityReason:'',basis:''});mark();renderPolicy();},'button secondary');add.disabled=!!frozen();policy.append(add,el('p','Категории из правил появляются в списке публикаций после сохранения. Каждая запись относится к одной категории; правило может объединять несколько категорий.','muted'));
    const grid=el('div',undefined,'policy-grid');
    for(const [key,label] of [['quorumNumerator','Кворум: числитель'],['quorumDenominator','Кворум: знаменатель'],['voteNumerator','Голоса за: числитель'],['voteDenominator','Голоса за: знаменатель']])grid.append(input(label,p[key],v=>{p[key]=v;mark();},{type:'number'}));
    const confirmation=check('Подтверждаю основания и применимость введённых правил к этой защите',p.confirmed,v=>{p.confirmed=v;changed();});confirmation.querySelector('input').id='policy-confirmation';
    policy.append(grid,input('Общее основание правил и редакция требований',p.basis,v=>{p.basis=v;mark();},{rows:3,max:4000}),confirmation,el('p',`Сохранённая версия правил: ${p.version}. Изменения создадут новую версию при сохранении.`,'muted'));
    if(p.registryVersion){policy.querySelectorAll('input,textarea,select,button').forEach(n=>{if(n.id!=='policy-confirmation')n.disabled=true;});policy.prepend(el('p',`Правила закреплены из общего реестра ${p.registryVersion.code} / ${p.registryVersion.version}. Для отдельных правок сначала отсоедините их от реестра с комментарием.`,'muted'));}
    renderRegistry();
  }
  function renderMeeting() {
    const m=project.meeting, list=$('members-list');list.replaceChildren();
    m.members.forEach((member,index)=> {
      const row=el('div',undefined,'member-row');row.append(input('ФИО члена совета',member.name,v=>{member.name=v;m.rosterConfirmed=false;m.openVoteConfirmed=false;changed(true);},{max:300}),check('Присутствует',member.present,v=>{member.present=v;m.rosterConfirmed=false;m.openVoteConfirmed=false;changed(true);}),btn('×',()=>{if(frozen())return;m.members.splice(index,1);m.rosterConfirmed=false;m.openVoteConfirmed=false;changed(true);renderMeeting();},'button quiet'));list.append(row);
    });
    const fields=$('meeting-fields');fields.replaceChildren();fields.append(check('Состав и присутствие проверены',m.rosterConfirmed,v=>{m.rosterConfirmed=v;changed(true);}));
    const grid=el('div',undefined,'vote-grid');for(const [key,label] of [['forVotes','Голосов за'],['againstVotes','Голосов против'],['invalidVotes','Недействительных бюллетеней']])grid.append(input(label,m[key],v=>{m[key]=v;m.openVoteConfirmed=false;changed(true);},{type:'number'}));
    fields.append(grid,input('Замечания на заседании',m.remarks,v=>{m.remarks=v;m.openVoteConfirmed=false;changed(true);},{rows:4,max:100000}),input('Ответы соискателя',m.responses,v=>{m.responses=v;m.openVoteConfirmed=false;changed(true);},{rows:4,max:100000}),check('Открытое голосование по текущему тексту состоялось, текст принят',m.openVoteConfirmed,v=>{m.openVoteConfirmed=v;changed(true);}));
    fields.querySelectorAll('input[type=number],textarea').forEach(n=>n.addEventListener('input',()=>{fields.querySelectorAll('input[type=checkbox]')[1].checked=false;}));
  }
  function renderResults(target,results) {
    const list=$(target);list.replaceChildren();results.forEach(f=>{const card=el('div',undefined,'check-row');card.dataset.status=f.status;card.append(el('strong',resultNames[f.status]||f.status),el('p',f.message),el('small',`Проверка ${f.code}. Правило ${f.ruleVersion}.`));f.fields.forEach(key=>{
      const section=key.startsWith('section.')?project.sections.find(s=>s.id===key.substring(8)):null;
      if(section)card.append(btn(section.title,()=>{showView('text');document.getElementById(`section-${section.id}`)?.scrollIntoView({behavior:'smooth',block:'start'});},'button quiet'));
      const fact=project.facts.find(f=>f.key===key);if(fact)card.append(btn(fact.label,()=>{showView('facts');$('fact-search').value='';renderFacts();document.getElementById(`fact-${key}`)?.scrollIntoView({behavior:'smooth',block:'center'});},'button quiet'));
    });
      if(f.calculation){const c=f.calculation,details=el('details');details.append(el('summary','Как посчитано'),el('p',`Категории: ${c.categories.join(', ')||'не заданы'}. Список ${c.listComplete?'полный':'не подтверждён как полный'}. Основание: ${c.basis||'не указано'}.`),el('p',`Применимость: ${c.applicabilityReason||'не обоснована'}.`));
        for(const [title,ids] of ProjectPresentation.publicationGroups(c)){details.append(el('strong',title));if(!ids.length)details.append(el('p','Нет записей'));ids.forEach(id=>{const pub=c.inputs.find(p=>p.id===id);details.append(el('p',pub?`${pub.citation} · ${pub.category}`:id));});}card.append(details);}
      list.append(card);});
  }
  function renderTranscript() {
    const report = transcriptReport; if (!report) return;
    renderResults('transcript-results', report.findings);
    const panel = $('transcript-results');
    panel.prepend(el('p', `Сверка с принятой редакцией ${report.acceptedVersion}, ${new Date(report.createdAt).toLocaleString('ru-RU')}. SHA-256 текста: ${report.transcriptSha256}`, 'muted'));
    const sourceLink = el('a', 'Скачать сохранённую стенограмму', 'text-link'); sourceLink.href = base + `/transcript-comparison/${encodeURIComponent(report.id)}/source`; panel.append(sourceLink);
    for (const item of report.comparisons || []) {
      const card = el('div', undefined, 'check-row'); card.dataset.status = item.status;
      card.append(el('strong', `${item.label}: ${item.status === 'CONFLICT' ? 'Числа различаются' : resultNames[item.status] || item.status}`), el('p', `Записано на заседании: ${item.recordedValue || 'не введено'}`), el('p', item.message));
      for (const fragment of item.fragments) card.append(el('blockquote', fragment.quote), el('small', `Позиции в сохранённом тексте UTF-16: ${fragment.start}–${fragment.end}`));
      panel.append(card);
    }
    $('download-transcript').hidden = false;
  }
  async function loadHistory() {
    const list=$('history-list');list.replaceChildren();
    const history=await api('/history');history.reverse().forEach(r=>{const row=el('div',undefined,'history-row'),left=el('div');left.append(el('strong',`Редакция ${r.version}: ${statuses[r.status]||r.status}`),el('p',`${r.actor}, ${new Date(r.savedAt).toLocaleString('ru-RU')}`),el('p',r.reason||''),el('small',`Карточка ${r.snapshotId}`));const links=el('div',undefined,'project-actions'),link=el('a','DOCX','text-link');link.href=base+`/versions/${r.version}/document.docx`;links.append(link,btn('JSON',()=>action(async()=>download(await api(`/versions/${r.version}`),`project-${defenseId}-v${r.version}.json`)),'button quiet'));row.append(left,links);list.append(row);});
  }
  function render() {
    $('project-content').hidden=!project;controls();if(!project)return;
    renderFacts();renderSections();renderPublications();renderMeeting();
    $('checks-list').replaceChildren();renderTemplateChain();
    $('docx-link').hidden=false;$('docx-link').href=base+`/versions/${project.version}/document.docx`;$('export-project').hidden=false;
    $('back-card').href=`/?defense=${defenseId}&snapshot=${project.snapshotId}`;
  }
  function showView(name) {
    view=name;document.querySelectorAll('.project-view').forEach(n=>{n.hidden=n.id!==`project-${name}`;});
    document.querySelectorAll('[data-view]').forEach(n=>n.setAttribute('aria-selected',String(n.dataset.view===name)));
    if(name==='history'&&project)action(loadHistory);
  }
  async function save(redraw=true) {
    if(!dirty||!project)return;
    const result=await api('','PUT',{expectedVersion:project.version,actor:actor(),reason:$('project-reason').value,
      facts:project.facts.map(({key,value,confirmed})=>({key,value,confirmed})),
      sections:project.sections.map(({id,text,confirmed,bases,claims})=>({id,text,confirmed,bases,claims:claims?.map(c=>({id:c.id,text:c.text,confirmed:c.confirmed,bases:c.bases.map(b=>b.factKey)}))})),
      publications:project.publications,specialtyMappings:project.specialtyMappings,
      policy:(({version,...policy})=>policy)(project.policy),meeting:project.meeting});
    project=result;dirty=false;try{localStorage.removeItem(draftKey);}catch{};
    render();
    $('docx-link').href=base+`/versions/${project.version}/document.docx`;
  }
  async function transition(kind) {
    await save();const reason=$('project-reason').value.trim();
    project=await api('/transition','POST',{expectedVersion:project.version,action:kind,actor:actor(),reason});render();message(statuses[project.status]);
  }
  function download(value,name) {const url=URL.createObjectURL(new Blob([JSON.stringify(value,null,2)],{type:'application/json'}));const link=el('a');link.href=url;link.download=name;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);}
  function templatePanel() {
    const panel=el('details',undefined,'panel');panel.id='template-panel';panel.append(el('summary','DOCX-шаблон заключения'));
    panel.append(el('p','Метки в основном тексте: {{fact.identity.applicant}}, {{fact.identity.title}}, {{fact.council}}, {{section.novelty}} и другие идентификаторы разделов. Метка раздела занимает отдельный абзац; метка должна быть набрана одним фрагментом форматирования. Шаблон сохраняется новой неизменяемой записью.','muted'));
    const list=el('select');list.id='template-list';panel.append(list);
    panel.append(btn('Применить выбранный шаблон',()=>action(async()=>{if(!list.value)throw new Error('Выберите шаблон.');await save();project=await api('/template','POST',{templateId:list.value,expectedVersion:project.version,actor:actor(),reason:$('project-reason').value});render();message('Шаблон выбран. Подтвердите разделы после проверки получившегося документа.');})));
    const link=el('a','Управление иерархией и редакциями шаблонов ↗','text-link');link.href='/catalog.html';link.target='_blank';link.rel='noopener';panel.append(link,btn('Обновить список шаблонов',()=>action(()=>loadTemplates()),'button quiet'));
    const chain=el('div');chain.id='template-chain';panel.append(chain);
    $('project-text').prepend(panel);
  }
  function synthesisPanel() {
    const panel=el('details',undefined,'panel');panel.id='synthesis-panel';
    panel.append(el('summary','Генерация текста по источникам'));
    const status=el('p','Проверяю доступность локальной модели…','muted');status.id='synthesis-model';panel.append(status,
      el('p','Сначала формируется отдельный черновик с цитатами и автоматическими проверками. Он не заменяет текст раздела до нажатия «Применить черновик». Смысл подтверждает проверяющий.','muted'));
    const list=el('select');list.id='synthesis-jobs';list.setAttribute('aria-label','Задание генерации');list.addEventListener('change',()=>{selectedSynthesis=list.value;loadSynthesis().catch(e=>message(e.message,true));});panel.append(list);
    panel.append(btn('Обновить задания генерации',()=>action(loadSynthesis),'button quiet'));
    const preview=btn('Скачать общий черновик DOCX',()=>action(async()=>{
      if(dirty)throw new Error('Сначала сохраните правки и подготовьте генерацию по сохранённой редакции.');
      const response=await fetch(base+`/semantic-jobs/preview.docx?expectedVersion=${project.version}`,{cache:'no-store'});
      if(!response.ok){const error=await response.json();throw new Error(error.detail||'Не удалось подготовить черновик.');}
      const url=URL.createObjectURL(await response.blob()),link=el('a');link.href=url;link.download=`conclusion-preview-${defenseId}-v${project.version}.docx`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
      message('Выгружен отдельный предварительный текст. Сохранённая редакция проекта и отметки проверки не изменены.');
    }));preview.id='semantic-preview-docx';panel.append(preview,
      el('p','В общий черновик попадут актуальные результаты, прошедшие автоматические проверки. Непроверенные источники сохранят пометки. Ручной текст не заменяется; отклонённые и устаревшие результаты не включаются.','muted'));
    const output=el('div');output.id='synthesis-result';panel.append(output);$('project-text').prepend(panel);
  }
  async function loadSynthesis() {
    clearTimeout(synthesisTimer);if(!project)return;
    synthesisJobs=await api('/semantic-jobs');
    const list=$('synthesis-jobs');list.replaceChildren(new Option('Выберите результат генерации',''));
    synthesisJobs.forEach(j=>{const section=project.sections.find(s=>s.id===j.sectionId);list.append(new Option(`${section?.title||j.sectionId} · ${synthesisNames[j.state]||j.state} · редакция ${j.expectedVersion}`,j.id));});
    if(!selectedSynthesis&&synthesisJobs.length)selectedSynthesis=synthesisJobs[0].id;
    list.value=selectedSynthesis;
    const selected=selectedSynthesis;
    synthesisDetail=selected?await api(`/semantic-jobs/${encodeURIComponent(selected)}`):null;
    if(selected!==selectedSynthesis)return;
    renderSynthesis();
    controls();
    if(synthesisJobs.some(j=>['QUEUED','RUNNING'].includes(j.state)))synthesisTimer=setTimeout(()=>loadSynthesis().catch(e=>message(e.message,true)),2500);
  }
  function renderSynthesis() {
    const output=$('synthesis-result');output.replaceChildren();
    let unsent=null;try{unsent=JSON.parse(localStorage.getItem(synthesisPendingKey)||'null');}catch{}
    if(unsent){
      if(synthesisJobs.some(j=>j.requestKey===unsent.requestKey)){try{localStorage.removeItem(synthesisPendingKey);}catch{}}
      else output.append(el('p','Есть запрос без подтверждения отправки. Повтор использует тот же ключ и не создаст второй запуск.','muted'),btn('Повторить отправку задания',()=>action(async()=>{const job=await api('/semantic-jobs','POST',unsent);selectedSynthesis=job.id;try{localStorage.removeItem(synthesisPendingKey);}catch{}await loadSynthesis();})));
    }
    if(!synthesisDetail){output.append(el('p','Запустите генерацию кнопкой под нужным разделом. Для предварительного просмотра достаточно выбранных цитат; применение требует подтверждённых полей-источников.','muted'));return;}
    const {job,input:context,draft}=synthesisDetail;const section=project.sections.find(s=>s.id===job.sectionId);
    output.append(el('h3',`${section?.title||job.sectionId}: ${synthesisNames[job.state]||job.state}`),el('p',`Редакция проекта ${job.expectedVersion}. Запустил: ${job.actor}. ${new Date(job.createdAt).toLocaleString('ru-RU')}`,'muted'));
    if(job.error)output.append(el('p',job.error,'claim-warning'));
    if(job.expectedVersion!==project.version&&job.state!=='APPLIED')output.append(el('p','Проект изменился после запуска. Этот результат можно просмотреть; для применения нужна новая генерация.','claim-warning'));
    if(draft){
      output.append(el('p',`Локальная модель ${draft.model}; обработка ${(draft.durationMillis/1000).toFixed(1)} с. Это черновик, проверка модели не заменяет проверку человеком.`,'muted'));
      draft.notes.forEach(note=>output.append(el('p',note,'muted')));
      draft.claims.forEach((claim,index)=>{
        const card=el('article',undefined,'claim-record');card.append(el('h4',`Утверждение ${index+1}`),el('p',claim.text,'synthesis-claim-text'));
        const verdict=draft.verification.find(v=>v.index===index+1);
        if(verdict)card.append(el('p',`${verdict.verdict==='SUPPORTED'?'Проверка модели: основание найдено':verdict.verdict==='UNCERTAIN'?'Проверка модели: недостаточно оснований':'Проверка модели: утверждение не подтверждено'}. ${verdict.reason}`,'muted'));
        claim.citations.forEach(citation=>{
          const packet=context.sources.find(s=>s.id===citation.sourceId);card.append(el('blockquote',citation.quote,'synthesis-quote'));
          if(packet){const exact=packet.source.quote.includes(citation.quote);card.append(btn(`${packet.source.filename} · ${packet.source.method==='DOCX_XML_BLOCKS'?'фрагмент':'с.'} ${packet.source.page}`,()=>source(exact?{...packet.source,quote:citation.quote}:packet.source),'button quiet'));
            card.append(btn(`${packet.confirmed?'✓ ':''}Проверить поле: ${packet.label}`,()=>{showView('facts');$('fact-search').value='';renderFacts();document.getElementById(`fact-${packet.factKey}`)?.scrollIntoView({behavior:'smooth',block:'center'});},'button quiet'));
          }
        });output.append(card);
      });
      draft.issues.forEach(issue=>output.append(el('p',`${issue.claimIndex?`Утверждение ${issue.claimIndex}: `:''}${issue.message} (${issue.code})`,'claim-warning')));
      output.append(btn('Скачать результат генерации',()=>download(synthesisDetail,`semantic-${defenseId}-${job.id}.json`),'button quiet'));
    }
    if(job.state==='READY'){
      const apply=btn('Применить черновик',()=>action(async()=>{
        if(dirty)throw new Error('Есть несохранённые правки. Сохраните их; если редакция изменится, выполните новую генерацию.');actor();
        let replaceManual=false;if(section?.manual){replaceManual=confirm('Заменить ручной текст раздела этим черновиком? Прежняя редакция останется в истории.');if(!replaceManual)return;}
        await api(`/semantic-jobs/${job.id}/apply`,'POST',{actor:actor(),reason:$('project-reason').value.trim()||'Применён черновик смысловой генерации',replaceManual});
        project=await api();dirty=false;render();await loadSynthesis();message('Черновик перенесён в раздел. Проверьте и подтвердите смысл каждого утверждения.');
      }),'button primary');apply.id='apply-synthesis';apply.disabled=pending||!!frozen()||dirty||job.expectedVersion!==project.version;output.append(apply);
    }
    if(job.state==='FAILED'&&job.attempts<3)output.append(btn('Повторить после сбоя',()=>action(async()=>{await api(`/semantic-jobs/${job.id}/retry`,'POST',{});await loadSynthesis();})));
  }
  async function loadTemplates(selected) {
    const response=await fetch('/api/v1/conclusion-templates',{cache:'no-store'});if(!response.ok)throw new Error('Не удалось прочитать каталог шаблонов.');const entries=await response.json();
    templateEntries=entries;const list=$('template-list');list.replaceChildren(new Option('Рабочая форма / выбрать загруженный шаблон',''));
    entries.forEach(t=>list.append(new Option(`${t.code?`${t.code} / ${t.version} · ${t.level}`:t.filename+' · прежний шаблон'} · ${t.degree==='DOCTOR'?'доктор':'кандидат'} · ${t.council||'общий'} · ${t.approvalBasis?'основание утверждения указано':'рабочий'}`,t.id)));
    list.value=selected || (project?.templateVersion.startsWith('uploaded:')?project.templateVersion.substring(9):'');
    renderTemplateChain();
  }
  function renderTemplateChain(){
    const panel=$('template-chain');if(!panel)return;panel.replaceChildren();if(!project?.templateVersion.startsWith('uploaded:'))return;
    let t=templateEntries.find(t=>t.id===project.templateVersion.substring(9)),chain=[];const seen=new Set();while(t&&!seen.has(t.id)){seen.add(t.id);chain.unshift(t);t=templateEntries.find(v=>v.id===t.parentId);}
    panel.append(el('h3','Зафиксированная цепочка'));chain.forEach(t=>panel.append(el('p',`${({NORMATIVE:'Нормативный образец',UNIVERSITY:'Университет',COUNCIL:'Совет',LEGACY:'Прежний шаблон'})[t.level]} · ${t.code||t.filename} / ${t.version}`),el('small',`SHA-256 ${t.sha256}`)));
  }
  function registryPanel(){const panel=el('section',undefined,'panel');panel.id='registry-panel';panel.append(el('h2','Общий реестр проверок'));const info=el('div');info.id='registry-current';const label=el('label','Редакция для этого проекта'),list=el('select');list.id='registry-list';label.append(list);panel.append(info,label,btn('Применить редакцию',()=>action(async()=>{if(dirty)throw new Error('Сначала сохраните правки проекта.');if(!list.value)throw new Error('Выберите редакцию реестра.');const reason=$('project-reason').value.trim();if(!reason)throw new Error('Укажите комментарий к смене правил.');project=await api('/registry','POST',{registryId:list.value,expectedVersion:project.version,actor:actor(),reason});render();message('Редакция закреплена. Проверьте и подтвердите применимость правил.');})),btn('Отсоединить реестр: оставить публикации и пороги',()=>action(async()=>{if(dirty)throw new Error('Сначала сохраните правки проекта.');if(!project.policy.registryVersion)throw new Error('Общий реестр не выбран.');const reason=$('project-reason').value.trim();if(!reason)throw new Error('Укажите причину отсоединения в комментарии к редакции.');project=await api('/registry/detach','POST',{expectedVersion:project.version,actor:actor(),reason});render();message('Реестр отсоединён. Проверки полей из него больше не выполняются. Правила публикаций и пороги сохранены в проекте; подтверждение снято.');})),btn('Обновить каталог',()=>action(loadRegistries),'button quiet'));const link=el('a','Открыть общий каталог ↗','text-link');link.href='/catalog.html';link.target='_blank';link.rel='noopener';panel.append(link);$('policy-fields').before(panel);}
  async function loadRegistries(){const r=await fetch('/api/v1/check-registry',{cache:'no-store'});if(!r.ok)throw new Error('Не удалось прочитать реестр проверок.');registryEntries=await r.json();renderRegistry();}
  function renderRegistry(){const list=$('registry-list'),info=$('registry-current');if(!list)return;list.replaceChildren(new Option('Выберите редакцию',''));registryEntries.forEach(v=>list.append(new Option(`${v.code} / ${v.version} · ${v.title} · ${v.validFrom} — ${v.validTo||'без конца'}`,v.id)));const v=project?.policy.registryVersion;list.value=v?.id||'';info.replaceChildren(el('p',v?`Закреплено: ${v.code} / ${v.version}. ${v.title}`:'Используются отдельные правила этого проекта.'));if(v){info.append(el('small',`SHA-256 ${v.sha256}`),el('p',`Основание: ${v.approvalBasis||'не указано'}`));const details=el('details');details.append(el('summary','Содержимое закреплённой редакции'));const pre=el('pre',JSON.stringify(v,null,2));pre.style.whiteSpace='pre-wrap';pre.style.overflowWrap='anywhere';details.append(pre);info.append(details);}controls();}
  function renderRegistryResults(report){const panel=$('checks-list');if(!report.registryResults?.length)return;panel.append(el('h2','Проверки общего реестра'));report.registryResults.forEach(r=>{const c=el('article',undefined,'project-record');c.append(el('strong',`${r.label}: ${resultNames[r.status]||r.status}`),el('p',r.message),el('p',`Основание: ${r.basis||'не указано'}`),el('small',`Редакция: ${r.registryVersion} · ${r.blocking?'блокирующая':'для проверки человеком'}`));r.inputs.forEach(s=>c.append(el('p',`${s.field}: ${s.value}`),btn(`${s.filename} · с. ${s.page}`,()=>source(s),'button quiet'),el('blockquote',s.quote)));panel.append(c);});}
  templatePanel();
  registryPanel();
  synthesisPanel();
  document.querySelectorAll('[data-view]').forEach(n=>n.addEventListener('click',()=>showView(n.dataset.view)));
  $('fact-search').addEventListener('input',()=>{if(project)renderFacts();});
  $('save-project').addEventListener('click',()=>action(async()=>{await save();message('Редакция проекта сохранена.');}));
  $('project-actor').addEventListener('input',()=>{try{localStorage.setItem('dissertation.local-reviewer',$('project-actor').value);}catch{}});
  $('generate-project').addEventListener('click',()=>action(async()=>{actor();await save();const latest=await fetch(`/api/v1/defenses/${encodeURIComponent(defenseId)}/document-extractions`);if(!latest.ok)throw new Error('Последняя карточка недоступна. Сначала загрузите документы.');snapshotId=(await latest.json()).id;project=await api('/generate','POST',{snapshotId,expectedVersion:project?.version||0,actor:actor(),reason:$('project-reason').value});dirty=false;render();message('Основания обновлены. Ручной текст сохранён. Подтвердите изменившиеся сведения.');}));
  $('refresh-project').addEventListener('click',()=>{if(dirty&&!confirm('Загрузить сохранённую редакцию? Несохранённый текст останется в резервном черновике браузера.'))return;action(async()=>{persistDraft();project=await api();dirty=false;render();message('Сохранённая редакция загружена.');});});
  $('add-publication').addEventListener('click',()=>{project.publications.push({id:crypto.randomUUID(),citation:'',category:'QUALIFYING',sourceKey:'',verified:false});project.policy.publicationListComplete=false;changed();renderPublications();});
  $('add-mapping').addEventListener('click',()=>{project.specialtyMappings.push({statement:'',sourceKey:'',passportPoint:'',passportSourceKey:'',sourceValue:'',sourceFingerprint:'',passportFingerprint:'',confirmed:false});changed();renderMappings();});
  $('add-member').addEventListener('click',()=>{project.meeting.members.push({name:'',present:true});project.meeting.rosterConfirmed=false;project.meeting.openVoteConfirmed=false;changed();renderMeeting();});
  $('run-checks').addEventListener('click',()=>action(async()=>{if(dirty)throw new Error('Сначала сохраните изменения.');const report=await api(`/check-report?expectedVersion=${project.version}`);findings=report.findings;renderResults('checks-list',findings);renderRegistryResults(report);}));
  $('download-checks').addEventListener('click',()=>action(async()=>{if(dirty)throw new Error('Сначала сохраните изменения.');const report=await api(`/check-report?expectedVersion=${project.version}`);findings=report.findings;download(report,`checks-${defenseId}-v${report.projectVersion}.json`);}));
  $('mark-checked').addEventListener('click',()=>action(()=>transition('CHECK')));
  $('record-negative').addEventListener('click',()=>{if(confirm('Зафиксировать отрицательный результат и завершить эту редакцию?'))action(()=>transition('RECORD_BALLOT'));});
  $('accept-project').addEventListener('click',()=>{if(confirm('Зафиксировать текущий текст как принятый? Эта редакция станет неизменяемой.'))action(()=>transition('ACCEPT'));});
  $('reopen-project').addEventListener('click',()=>action(()=>transition('REOPEN')));
  $('export-project').addEventListener('click',()=>action(async()=>{if(dirty)throw new Error('Сначала сохраните правки для выгрузки конкретной редакции.');download(await api(`/versions/${project.version}/card.json`),`defense-${defenseId}-project-v${project.version}.json`);}));
  $('formalize-project').addEventListener('click',()=>action(()=>transition('FORMALIZE')));
  $('save-offline-accepted').addEventListener('click',()=>action(async()=>{
    if (dirty) throw new Error('Сначала сохраните сведения заседания и остальные правки.');
    const file = $('offline-document').files[0], reason = $('project-reason').value.trim();
    if (!file || !/\.docx$/i.test(file.name) || file.size > 5 * 1024 * 1024) throw new Error('Выберите текстовый DOCX размером до 5 МБ.');
    if (!reason) throw new Error('Укажите в комментарии основание и обстоятельства принятия текста вне приложения.');
    if (!$('offline-confirmed').checked) throw new Error('Подтвердите принятие именно этого файла советом.');
    if (!confirm('Зафиксировать этот DOCX как принятый текст? После фиксации его нельзя редактировать.')) return;
    const data = new FormData(); data.append('file', file); data.append('expectedVersion', project.version); data.append('actor', actor()); data.append('reason', reason); data.append('confirmed', 'true');
    const response = await fetch(base + '/offline-acceptance', {method:'POST', body:data, headers:{Accept:'application/json'}});
    const body = await response.json(); if (!response.ok) throw new Error(body.detail || `Ошибка ${response.status}`);
    project = body; dirty = false; render(); await loadHistory(); message('Принятый DOCX сохранён без изменения файла. Его версия и SHA-256 записаны в истории.');
  }));
  $('transcript-file').addEventListener('change',()=>action(async()=>{
    const file = $('transcript-file').files[0]; if (!file) return;
    if (/\.docx$/i.test(file.name)) {
      if (file.size > 5 * 1024 * 1024) throw new Error('DOCX должен быть не больше 5 МБ.');
      const data = new FormData(); data.append('file',file);
      const response = await fetch('/api/v1/document-text/docx',{method:'POST',body:data,headers:{Accept:'application/json'}});
      const body = await response.json(); if (!response.ok) throw new Error(body.detail || `Ошибка ${response.status}`);
      $('transcript-text').value = body.text; message(`Прочитан ${file.name}. Нажмите «Сопоставить с принятой редакцией», чтобы сохранить сверку.`); return;
    }
    if (!/\.txt$/i.test(file.name) || file.size > 8 * 1024 * 1024) throw new Error('Выберите TXT UTF-8 размером до 8 МБ.');
    let text; try { text = new TextDecoder('utf-8', {fatal:true}).decode(await file.arrayBuffer()); } catch { throw new Error('Не удалось прочитать UTF-8. Сохраните стенограмму в TXT UTF-8 или вставьте текст.'); }
    if (text.length > 2000000) throw new Error('В стенограмме допускается до 2 000 000 символов.');
    $('transcript-text').value = text; message(`Загружен ${file.name}. Нажмите «Сопоставить с принятой редакцией», чтобы сохранить сверку.`);
  }));
  $('compare-transcript').addEventListener('click',()=>action(async()=>{transcriptReport=await api('/transcript-comparison','POST',{text:$('transcript-text').value});renderTranscript();message('Сверка записей заседания сохранена отдельным отчётом. Принятый текст сохранён без изменений.');}));
  $('download-transcript').addEventListener('click',()=>download(transcriptReport,`transcript-check-${defenseId}-v${transcriptReport.acceptedVersion}.json`));
  window.addEventListener('beforeunload',e=>{if(dirty||pending){persistDraft();e.preventDefault();e.returnValue='';}});
  async function init() {
    if(!/^[0-9a-f-]{36}$/i.test(defenseId||''))throw new Error('Откройте подготовку заключения из карточки защиты.');
    $('back-card').href=`/?defense=${defenseId}${snapshotId?`&snapshot=${snapshotId}`:''}`;
    try{$('project-actor').value=localStorage.getItem('dissertation.local-reviewer')||'';}catch{};
    if(!snapshotId){const response=await fetch(`/api/v1/defenses/${defenseId}/document-extractions`);if(!response.ok)throw new Error('Для этой защиты сначала загрузите документы.');snapshotId=(await response.json()).id;}
    project=await api();
    try {const saved=JSON.parse(localStorage.getItem(draftKey)||'null');if(saved&&project&&saved.baseVersion===project.version&&!frozen()){project=saved.project;dirty=true;message('Восстановлены несохранённые правки из этого браузера. Проверьте их и сохраните.');}else if(saved){const box=$('project-notice');message('Есть резервный черновик другой редакции. Он не подставлен поверх серверной версии.');box.append(btn('Скачать резервный черновик',()=>download(saved,`unsaved-project-${defenseId}.json`),'button quiet'));}}catch{};
    render();
    if(project){const reports=await api('/transcript-comparison');if(reports.length){transcriptReport=reports[0];renderTranscript();}}
    await loadTemplates();
    await loadRegistries();
    if(project)await loadSynthesis();const model=await api('/semantic-jobs/model');$('synthesis-model').textContent=model.message+(model.model?` Модель: ${model.model}.`:'');
  }
  action(init);
})();
