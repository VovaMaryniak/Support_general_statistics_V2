// ---------- Пакетне заповнення карток: лічильник, масова категорія, попередження про незбережене ----------
(function () {
  const form = document.querySelector('[data-batch-form]');
  if (!form) return;
  const rows = [...form.querySelectorAll('.batch-row')];
  const out = form.querySelector('[data-batch-count]');
  const word = form.querySelector('[data-batch-word]');
  const save = form.querySelector('[data-batch-save]');
  const bulkCat = form.querySelector('[data-batch-bulk-cat]');
  const bulkApply = form.querySelector('[data-batch-bulk-apply]');
  const all = form.querySelector('[data-batch-all]');
  let submitting = false;

  const plural = (n, one, few, many) => {
    const m = Math.abs(n) % 100, d = m % 10;
    return m >= 11 && m <= 14 ? many : d === 1 ? one : d >= 2 && d <= 4 ? few : many;
  };
  const field = (r, p) => r.querySelector('[name^="' + p + '_"]');
  const state = (r) => {
    const q = field(r, 'q').value.trim(), c = field(r, 'cat').value, cm = field(r, 'c').value.trim();
    if (q || c) return 'ok';
    return cm ? 'bad' : 'empty'; // лише коментар — картка все одно лишиться «без картки»
  };

  function refresh() {
    let ok = 0, bad = 0;
    rows.forEach((r) => {
      const s = state(r);
      r.classList.toggle('is-ok', s === 'ok');
      r.classList.toggle('is-bad', s === 'bad');
      if (s === 'ok') ok++;
      if (s === 'bad') bad++;
    });
    out.textContent = ok;
    word.textContent = plural(ok, 'картку заповнено', 'картки заповнено', 'карток заповнено');
    save.disabled = ok === 0;
    save.querySelector('span').textContent = ok ? 'Зберегти ' + ok + ' ' + plural(ok, 'картку', 'картки', 'карток') : 'Зберегти';
    save.title = bad ? 'У ' + bad + ' ' + plural(bad, 'рядку', 'рядках', 'рядках') + ' є лише коментар — додайте питання або категорію' : '';
  }

  function selected() { return rows.filter((r) => r.querySelector('[data-batch-sel]').checked); }
  function refreshBulk() {
    const n = selected().length;
    bulkApply.disabled = !n || !bulkCat.value;
    bulkApply.textContent = n ? 'Застосувати до вибраних (' + n + ')' : 'Застосувати до вибраних';
    rows.forEach((r) => r.classList.toggle('is-sel', r.querySelector('[data-batch-sel]').checked));
  }

  form.addEventListener('input', refresh);
  form.addEventListener('change', (e) => {
    if (e.target.matches('[data-batch-sel]')) {
      all.checked = selected().length === rows.length;
      refreshBulk();
    }
    refresh();
  });
  all.addEventListener('change', () => { rows.forEach((r) => { r.querySelector('[data-batch-sel]').checked = all.checked; }); refreshBulk(); });
  bulkCat.addEventListener('change', refreshBulk);
  bulkApply.addEventListener('click', () => {
    selected().forEach((r) => {
      const s = field(r, 'cat');
      s.value = bulkCat.value;
      s.dispatchEvent(new Event('change', { bubbles: true }));
      r.querySelector('[data-batch-sel]').checked = false;
    });
    all.checked = false;
    refreshBulk();
    refresh();
  });

  // Попередження, якщо йдуть зі сторінки з незбереженими даними
  const dirty = () => rows.some((r) => state(r) !== 'empty');
  window.addEventListener('beforeunload', (e) => { if (!submitting && dirty()) { e.preventDefault(); e.returnValue = ''; } });
  form.querySelectorAll('[data-batch-leave]').forEach((a) => a.addEventListener('click', (e) => {
    if (dirty() && !confirm('Введені дані не збережено. Піти зі сторінки?')) e.preventDefault(); else submitting = true;
  }));
  document.querySelectorAll('[data-batch-leave]').forEach((a) => { if (!form.contains(a)) a.addEventListener('click', (e) => {
    if (dirty() && !confirm('Введені дані не збережено. Піти зі сторінки?')) e.preventDefault(); else submitting = true;
  }); });

  form.addEventListener('submit', (e) => {
    const bad = rows.filter((r) => state(r) === 'bad');
    if (bad.length) {
      e.preventDefault();
      bad[0].scrollIntoView({ block: 'center', behavior: 'smooth' });
      field(bad[0], 'q').focus();
      alert('У ' + bad.length + ' ' + plural(bad.length, 'рядку', 'рядках', 'рядках') + ' є лише коментар. Додайте питання або категорію — інакше картка лишиться «без картки».');
      return;
    }
    submitting = true;
    save.disabled = true;
    save.querySelector('span').textContent = 'Зберігаю…';
  });
  document.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
      e.preventDefault();
      if (!save.disabled) form.requestSubmit(save);
    }
  });
  refresh();
})();
