// ---------- «Статистика дзвінків Binotel»: швидке заповнення картки збоку ----------
(function () {
  const list = document.querySelector('[data-call-list]');
  const qf = document.querySelector('[data-qf]');
  if (!list || !qf) return;
  const backdrop = document.querySelector('[data-qf-backdrop]');
  const form = qf.querySelector('[data-qf-form]');
  const err = qf.querySelector('[data-qf-error]');
  const csrf = document.querySelector('meta[name=_csrf]');
  const csrfHeader = document.querySelector('meta[name=_csrf_header]');
  const FIELDS = ['customerOrg', 'customerName', 'customerPosition', 'question', 'comment', 'categoryId'];
  let row = null, busy = false, nextAfterSave = true;

  const setField = (name, value) => {
    const el = form.elements[name];
    if (!el) return;
    el.value = value || '';
    el.dispatchEvent(new Event(el.tagName === 'SELECT' ? 'change' : 'input', { bubbles: true }));
  };

  // Рядок → клік відкриває повну картку (крім кнопок і посилань)
  list.addEventListener('click', (e) => {
    const r = e.target.closest('.call-row');
    if (!r) return;
    if (e.target.closest('[data-qf-open]')) { e.preventDefault(); open(r); return; }
    if (e.target.closest('a, button, input, select, textarea')) return;
    if (window.getSelection && String(window.getSelection()).length) return; // виділяють текст
    window.location = r.dataset.href;
  });

  function open(r) {
    row = r;
    list.querySelectorAll('.call-row.active').forEach((x) => x.classList.remove('active'));
    r.classList.add('active');
    let v = [];
    try { v = JSON.parse(r.dataset.card || '[]'); } catch (e) { v = []; }
    FIELDS.forEach((f, i) => setField(f, v[i]));
    qf.querySelector('[data-qf-when]').textContent = r.querySelector('.call-when .cell-main').textContent
      + ' · ' + (r.querySelector('.call-when .cell-sub') || {}).textContent;
    const org = v[0] || 'Дзвінок';
    qf.querySelector('[data-qf-title]').textContent = v[1] ? v[1] + ' · ' + org : org;
    const phone = r.querySelector('.call-phone span');
    qf.querySelector('[data-qf-phone]').textContent = phone ? phone.textContent : '';
    qf.querySelector('[data-qf-full]').href = r.dataset.href;
    err.hidden = true;
    qf.hidden = false;
    backdrop.hidden = false;
    requestAnimationFrame(() => { qf.classList.add('open'); backdrop.classList.add('open'); });
    document.body.classList.add('qf-lock');
    setTimeout(() => form.elements.question.focus(), 60);
    r.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }

  function close() {
    qf.classList.remove('open');
    backdrop.classList.remove('open');
    document.body.classList.remove('qf-lock');
    setTimeout(() => { qf.hidden = true; backdrop.hidden = true; }, 180);
    if (row) row.classList.remove('active');
    row = null;
  }

  const nextRow = (from) => {
    const rows = [...list.querySelectorAll('.call-row[data-nocard="true"]')];
    const after = rows.filter((x) => x !== from && (from.compareDocumentPosition(x) & Node.DOCUMENT_POSITION_FOLLOWING));
    return after[0] || rows.find((x) => x !== from) || null;
  };

  const text = (r, f, v) => { const el = r.querySelector('[data-f="' + f + '"]'); if (el) { el.textContent = v || ''; el.title = v || ''; } };

  function update(r, d) {
    r.dataset.card = JSON.stringify([d.customerOrg, d.customerName, d.customerPosition, d.question, d.comment, d.categoryId]);
    r.dataset.nocard = String(d.cardMissing);
    const org = r.querySelector('[data-f="org"]');
    org.textContent = d.customerOrg || 'Заклад не вказано';
    org.classList.toggle('muted', !d.customerOrg);
    text(r, 'name', d.customerName);
    text(r, 'position', d.customerPosition);
    text(r, 'question', d.question);
    text(r, 'comment', d.comment);
    const cat = r.querySelector('[data-f="category"]');
    cat.textContent = d.category; cat.hidden = !d.category;
    r.querySelectorAll('.call-empty').forEach((x) => x.remove());
    if (!d.cardMissing) {
      r.classList.remove('s-nocard'); r.classList.add('s-ok', 'just-saved');
      r.querySelectorAll('.call-meta .badge.warn').forEach((b) => { b.className = 'badge ok'; b.textContent = 'Прийнятий'; });
      const btn = r.querySelector('[data-qf-open]');
      if (btn) { btn.classList.remove('btn-primary'); btn.querySelector('span').textContent = 'Змінити'; }
      setTimeout(() => r.classList.remove('just-saved'), 1600);
      bump(-1);
    }
  }

  // Лічильники «Без картки» і смуга прогресу
  function bump(delta) {
    const tab = document.querySelector('.tabs a[href*="view=nocard"] .badge');
    if (tab) {
      const n = Math.max(0, (parseInt(tab.textContent.replace(/\D/g, ''), 10) || 0) + delta);
      tab.textContent = n;
      if (!n) tab.classList.remove('warn');
    }
    const p = document.querySelector('.call-progress');
    if (!p) return;
    const b = p.querySelector('.cp-text b');
    const m = /([\d\s ]+) з ([\d\s ]+)/.exec(b.textContent);
    if (!m) return;
    const total = parseInt(m[2].replace(/\D/g, ''), 10), filled = Math.min(total, parseInt(m[1].replace(/\D/g, ''), 10) - delta);
    b.textContent = 'Картки заповнено: ' + filled.toLocaleString('uk') + ' з ' + total.toLocaleString('uk');
    const pct = total ? Math.floor(filled * 100 / total) : 0;
    p.querySelector('.cp-text .muted').textContent = pct + '%';
    p.querySelector('.cp-bar span').style.width = pct + '%';
    const left = total - filled, cta = p.querySelector('[data-qf-first]');
    if (cta && left <= 0) cta.remove();
  }

  async function save() {
    if (busy || !row) return;
    if (!form.elements.question.value.trim() && !form.elements.categoryId.value) {
      err.textContent = 'Заповніть питання клієнта або оберіть категорію — інакше дзвінок лишиться «без картки».';
      err.hidden = false;
      form.elements.question.focus();
      return;
    }
    busy = true;
    qf.classList.add('busy');
    err.hidden = true;
    const body = new URLSearchParams();
    FIELDS.forEach((f) => body.append(f, form.elements[f].value));
    const h = { 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' };
    if (csrf && csrfHeader) h[csrfHeader.content] = csrf.content;
    try {
      const res = await fetch('/interactions/' + row.dataset.id + '/quick', { method: 'POST', headers: h, body, credentials: 'same-origin' });
      if (!res.ok || !(res.headers.get('content-type') || '').includes('json')) throw new Error(res.status === 401 || res.status === 419 || res.status === 403 ? 'Сесія завершилась — оновіть сторінку й увійдіть знову. Скопіюйте введений текст, щоб не втратити його.' : 'Не вдалося зберегти (' + res.status + ').');
      const d = await res.json();
      const saved = row;
      update(saved, d);
      toast('Картку збережено');
      if (nextAfterSave) {
        const n = nextRow(saved);
        if (n) { open(n); return; }
        const more = document.querySelector('[data-qf-first]');
        close();
        toast(more || list.querySelector('.call-row[data-nocard="true"]') ? 'На цій сторінці більше немає дзвінків без картки' : 'Усі картки на сторінці заповнено 🎉');
      } else close();
    } catch (e) {
      err.textContent = e.message || 'Не вдалося зберегти';
      err.hidden = false;
    } finally {
      busy = false;
      qf.classList.remove('busy');
    }
  }

  function toast(msg) {
    const t = document.createElement('div');
    t.className = 'qf-toast';
    t.textContent = msg;
    document.body.append(t);
    requestAnimationFrame(() => t.classList.add('show'));
    setTimeout(() => { t.classList.remove('show'); setTimeout(() => t.remove(), 250); }, 1800);
  }

  qf.querySelector('[data-qf-next]').addEventListener('click', () => { nextAfterSave = true; });
  qf.querySelector('[data-qf-save]').addEventListener('click', () => { nextAfterSave = false; });
  form.addEventListener('submit', (e) => { e.preventDefault(); save(); });
  qf.querySelector('[data-qf-close]').addEventListener('click', close);
  backdrop.addEventListener('click', close);
  document.addEventListener('keydown', (e) => {
    if (qf.hidden) return;
    if (e.key === 'Escape' && !document.querySelector('.pk-panel, .dp-panel')) { e.preventDefault(); close(); }
    if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); nextAfterSave = true; save(); }
  });

  // «Заповнити N карток підряд»
  const first = document.querySelector('[data-qf-first]');
  if (first) first.addEventListener('click', (e) => {
    e.preventDefault();
    const r = list.querySelector('.call-row[data-nocard="true"]');
    if (r) open(r); else window.location = first.dataset.nocardUrl + '&fill=1';
  });
  // Перейшли з «Заповнити підряд» на вкладку «Без картки» — одразу відкриваємо першу
  if (new URLSearchParams(location.search).get('fill') === '1') {
    const r = list.querySelector('.call-row[data-nocard="true"]');
    if (r) open(r);
  }
})();
