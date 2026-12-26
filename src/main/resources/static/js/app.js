// Мобільне меню
document.addEventListener('click', (e) => {
  const toggle = e.target.closest('[data-menu-toggle]');
  const sidebar = document.querySelector('.sidebar');
  if (toggle) { sidebar.classList.toggle('open'); return; }
  if (sidebar && sidebar.classList.contains('open') && !e.target.closest('.sidebar')) sidebar.classList.remove('open');
});

// Клікабельні рядки таблиць
document.addEventListener('click', (e) => {
  const row = e.target.closest('tr[data-href]');
  if (row && !e.target.closest('a, button, input, select, form')) window.location = row.dataset.href;
});

// Автоматичне застосування фільтрів при зміні select
document.querySelectorAll('form[data-autosubmit] select, form[data-autosubmit] input[type=date]').forEach((el) => {
  el.addEventListener('change', () => el.form.requestSubmit());
});

// Drag & drop для імпорту
document.querySelectorAll('.dropzone').forEach((zone) => {
  const input = zone.querySelector('input[type=file]');
  const label = zone.querySelector('.file-name');
  const show = () => { if (label) label.textContent = input.files.length ? input.files[0].name : ''; };
  input.addEventListener('change', show);
  ['dragenter', 'dragover'].forEach((ev) => zone.addEventListener(ev, (e) => { e.preventDefault(); zone.classList.add('drag'); }));
  ['dragleave', 'drop'].forEach((ev) => zone.addEventListener(ev, (e) => { e.preventDefault(); zone.classList.remove('drag'); }));
  zone.addEventListener('drop', (e) => { if (e.dataTransfer.files.length) { input.files = e.dataTransfer.files; show(); } });
});

// Підтвердження небезпечних дій
document.addEventListener('submit', (e) => {
  const msg = e.target.dataset.confirm;
  if (msg && !confirm(msg)) e.preventDefault();
});

// Копіювання тексту (напр. повідомлення клієнту про виправлення бага)
document.addEventListener('click', (e) => {
  const b = e.target.closest('[data-copy]');
  if (!b) return;
  const done = () => {
    const label = b.querySelector('span') || b;
    const old = label.textContent;
    label.textContent = 'Скопійовано ✓';
    setTimeout(() => { label.textContent = old; }, 1600);
  };
  if (navigator.clipboard && window.isSecureContext) navigator.clipboard.writeText(b.dataset.copy).then(done);
  else {
    const t = document.createElement('textarea');
    t.value = b.dataset.copy; document.body.appendChild(t); t.select();
    try { document.execCommand('copy'); done(); } finally { t.remove(); }
  }
});

// ---------- Нагадування: опитування сервера, спливаюче вікно, сповіщення браузера ----------
(function () {
  if (document.body.dataset.notify !== 'true') return;
  const csrf = document.querySelector('meta[name=_csrf]');
  const csrfHeader = document.querySelector('meta[name=_csrf_header]');
  const badge = document.querySelector('[data-notes-badge]');
  const canNotify = 'Notification' in window;
  let box;

  // Банер на сторінці «Закладки та нагадування»: запропонувати увімкнути сповіщення браузера
  const perm = document.querySelector('[data-notify-perm]');
  const denied = document.querySelector('[data-notify-denied]');
  const showPerm = () => {
    if (!canNotify) return;
    if (perm) perm.hidden = Notification.permission !== 'default';
    if (denied) denied.hidden = Notification.permission !== 'denied';
  };
  showPerm();
  const enable = document.querySelector('[data-notify-enable]');
  if (enable) enable.addEventListener('click', () => {
    Notification.requestPermission().then(() => {
      showPerm();
      if (Notification.permission === 'granted') new Notification('Сповіщення увімкнено', { body: 'Нагадування з’являтимуться тут у визначений час.', icon: '/favicon.svg' });
    });
  });

  const setBadge = (n) => { if (badge) { badge.textContent = n; badge.hidden = !n; } };
  const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; };

  const quick = (id, action, how) => {
    const body = new URLSearchParams({ action, how: how || '' });
    const headers = { 'Content-Type': 'application/x-www-form-urlencoded' };
    if (csrf && csrfHeader) headers[csrfHeader.content] = csrf.content;
    return fetch('/notes/' + id + '/quick', { method: 'POST', headers, body, credentials: 'same-origin' })
      .then((r) => r.json()).then((r) => { if (r.due != null) setBadge(r.due); return r; });
  };

  const toast = (n) => {
    if (!box) { box = el('div', 'toasts'); box.setAttribute('aria-live', 'assertive'); document.body.appendChild(box); }
    const t = el('div', 'toast');
    const head = el('div', 'toast-head');
    head.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/></svg>';
    head.appendChild(el('span', null, 'Нагадування'));
    const x = el('button', 'x', '×'); x.type = 'button'; x.title = 'Закрити'; x.onclick = () => t.remove();
    head.appendChild(x);
    t.appendChild(head);
    t.appendChild(el('h4', null, n.title));
    if (n.body) t.appendChild(el('p', null, n.body));
    t.appendChild(el('div', 'when', n.when + (n.repeat ? ' · ' + n.repeat.toLowerCase() : '')));
    const acts = el('div', 'acts');
    const btn = (label, cls, fn) => { const b = el('button', 'btn ' + cls, label); b.type = 'button'; b.onclick = fn; acts.appendChild(b); return b; };
    const finish = (p) => p.then((r) => { t.replaceChildren(el('div', 'when', r.message || 'Готово')); setTimeout(() => t.remove(), 2500); })
      .catch(() => { t.querySelector('.when').textContent = 'Не вдалося зберегти — спробуйте на сторінці закладок'; });
    btn('Виконано', 'btn-primary', () => finish(quick(n.id, 'done')));
    btn('15 хв', '', () => finish(quick(n.id, 'snooze', '15')));
    btn('1 год', '', () => finish(quick(n.id, 'snooze', '60')));
    const open = el('a', 'btn btn-ghost', 'Відкрити'); open.href = '/notes?tab=reminders#note-' + n.id; acts.appendChild(open);
    t.appendChild(acts);
    box.appendChild(t);
  };

  const sysNotify = (n) => {
    if (!canNotify || Notification.permission !== 'granted') return;
    try {
      const s = new Notification('🔔 ' + n.title, { body: (n.body ? n.body + '\n' : '') + n.when, icon: '/favicon.svg', tag: 'note-' + n.id, requireInteraction: true });
      s.onclick = () => { window.focus(); s.close(); };
    } catch (e) { /* деякі мобільні браузери не підтримують сповіщення без service worker */ }
  };

  const beep = () => {
    try {
      const a = new (window.AudioContext || window.webkitAudioContext)();
      const o = a.createOscillator(); const g = a.createGain();
      o.frequency.value = 880; g.gain.setValueAtTime(.08, a.currentTime); g.gain.exponentialRampToValueAtTime(.0001, a.currentTime + .6);
      o.connect(g); g.connect(a.destination); o.start(); o.stop(a.currentTime + .6);
    } catch (e) { /* звук не обов'язковий */ }
  };

  const poll = () => {
    fetch('/notes/due', { credentials: 'same-origin', headers: { Accept: 'application/json' } })
      .then((r) => (r.ok && (r.headers.get('content-type') || '').includes('json') ? r.json() : null))
      .then((r) => {
        if (!r) return;
        setBadge(r.due);
        if (r.items.length) beep();
        r.items.forEach((n) => { toast(n); sysNotify(n); });
      })
      .catch(() => {});
  };
  poll();
  setInterval(poll, 30000);
})();

// Бокове меню: показати активний пункт, якщо він за межами видимої частини списку
(function () {
  const nav = document.querySelector('.sidebar .nav');
  const active = nav && nav.querySelector('a.active');
  if (!active) return;
  const n = nav.getBoundingClientRect(), a = active.getBoundingClientRect();
  if (a.bottom > n.bottom || a.top < n.top) nav.scrollTop += a.top - n.top - (n.height - a.height) / 2;
})();

// ---------- Шаблони відповідей: поля {Ім’я}, живий перегляд, копіювання ----------
(function () {
  const cards = document.querySelectorAll('[data-tpl]');
  const FIELD = /\{([^{}\n]{1,40})\}/g;
  const csrf = document.querySelector('meta[name=_csrf]');
  const csrfHeader = document.querySelector('meta[name=_csrf_header]');

  const fill = (card, dropEmpty) => {
    const vals = {};
    card.querySelectorAll('[data-field]').forEach((i) => { vals[i.dataset.field] = i.value.trim(); });
    let text = card.dataset.body.replace(FIELD, (m, name) => {
      const v = vals[name.trim()];
      return v ? v : (dropEmpty ? '' : m);
    });
    if (dropEmpty) text = text.replace(/[ \t]*(«\s*»|„\s*“)/g, '').replace(/\(\s*\)/g, '').replace(/[ \t]+([,.!?;:])/g, '$1').replace(/[ \t]{2,}/g, ' ').replace(/,\s*([!.?])/g, '$1');
    return text;
  };

  const render = (card) => {
    const box = card.querySelector('[data-tpl-text]');
    const vals = {};
    card.querySelectorAll('[data-field]').forEach((i) => { vals[i.dataset.field] = i.value.trim(); });
    box.textContent = '';
    const body = card.dataset.body;
    let last = 0;
    for (const m of body.matchAll(FIELD)) {
      box.append(document.createTextNode(body.slice(last, m.index)));
      const mark = document.createElement('mark');
      const v = vals[m[1].trim()];
      mark.textContent = v || m[0];
      if (v) mark.className = 'filled';
      box.append(mark);
      last = m.index + m[0].length;
    }
    box.append(document.createTextNode(body.slice(last)));
  };

  const copy = (text) => {
    if (navigator.clipboard && window.isSecureContext) return navigator.clipboard.writeText(text);
    const t = document.createElement('textarea');
    t.value = text; document.body.appendChild(t); t.select();
    try { document.execCommand('copy'); } finally { t.remove(); }
    return Promise.resolve();
  };

  cards.forEach((card) => {
    render(card);
    card.querySelectorAll('[data-field]').forEach((i) => i.addEventListener('input', () => { i.classList.remove('need'); render(card); }));
    const btn = card.querySelector('[data-tpl-copy]');
    const label = btn.querySelector('span');
    let warned = false;
    btn.addEventListener('click', () => {
      const empty = [...card.querySelectorAll('[data-field]')].filter((i) => !i.value.trim());
      if (empty.length && !warned) {
        empty.forEach((i) => i.classList.add('need'));
        empty[0].focus();
        warned = true;
        label.textContent = 'Заповніть поля або натисніть ще раз';
        setTimeout(() => { warned = false; label.textContent = 'Копіювати'; }, 5000);
        return;
      }
      warned = false;
      copy(fill(card, true)).then(() => {
        label.textContent = 'Скопійовано ✓';
        btn.classList.add('copied');
        setTimeout(() => { label.textContent = 'Копіювати'; btn.classList.remove('copied'); }, 1800);
        const h = {};
        if (csrf && csrfHeader) h[csrfHeader.content] = csrf.content;
        fetch('/templates/' + card.dataset.id + '/used', { method: 'POST', headers: h, credentials: 'same-origin' }).catch(() => {});
      });
    });
  });

  // Вставка поля у текст шаблону в позицію курсора
  const area = document.querySelector('[data-tpl-body]');
  document.querySelectorAll('[data-insert]').forEach((b) => b.addEventListener('click', () => {
    if (!area) return;
    const s = area.selectionStart ?? area.value.length, e = area.selectionEnd ?? s;
    area.setRangeText(b.dataset.insert, s, e, 'end');
    area.focus();
  }));
})();

// ---------- Швидкі переходи: сторінка починає завантажуватися, щойно курсор затримався на посиланні ----------
// Chrome / Edge: Speculation Rules (працює і для сторінок, які браузер не зберігає в кеші)
(function () {
  const conn = navigator.connection;
  if (conn && (conn.saveData || /2g/.test(conn.effectiveType || ''))) return; // економія трафіку
  if (!(window.HTMLScriptElement && HTMLScriptElement.supports && HTMLScriptElement.supports('speculationrules'))) return;
  const s = document.createElement('script');
  s.type = 'speculationrules';
  s.textContent = JSON.stringify({
    prefetch: [{
      where: { and: [
        { href_matches: '/*' },
        { not: { href_matches: '/*export.xlsx*' } },
        { not: { href_matches: '/*/import*' } },
        { not: { href_matches: '/import*' } },
        { not: { href_matches: '/logout*' } },
        { not: { href_matches: '/*download*' } },
        { not: { selector_matches: '[target=_blank], [download], [data-no-prefetch]' } }
      ] },
      eagerness: 'moderate'
    }]
  });
  document.head.appendChild(s);
})();
