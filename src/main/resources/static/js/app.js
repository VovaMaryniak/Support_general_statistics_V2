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
