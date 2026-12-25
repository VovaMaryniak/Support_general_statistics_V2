// ---------- Зручні поля вибору у всій системі ----------
// • <select> → охайний список з пошуком (коли варіантів багато) і хрестиком «очистити»;
// • <input list="…"> (підказки з довідника) → випадний список зі збігами, підсвіткою і хрестиком.
// Оригінальні поля лишаються у формі (значення, required, onchange працюють як раніше).
// Щоб лишити звичайне поле, додайте атрибут data-native.
(function () {
  const touch = matchMedia('(pointer: coarse)').matches;
  const MAX = 80;
  let open = null; // { panel, close }

  const el = (tag, cls, text) => {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  };
  const norm = (s) => (s || '').toLocaleLowerCase('uk').replace(/[’'`ʼ]/g, '\'').trim();
  const fire = (node, type) => node.dispatchEvent(new Event(type, { bubbles: true }));

  const clearBtn = (label) => {
    const b = el('button', 'pk-clear');
    b.type = 'button';
    b.tabIndex = -1;
    b.setAttribute('aria-label', label || 'Очистити');
    b.title = label || 'Очистити';
    b.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>';
    return b;
  };

  // Текст із підсвіткою збігу (без innerHTML для даних)
  const mark = (li, text, q) => {
    const i = q ? norm(text).indexOf(q) : -1;
    if (i < 0) { li.append(document.createTextNode(text)); return; }
    li.append(document.createTextNode(text.slice(0, i)));
    li.append(el('mark', null, text.slice(i, i + q.length)));
    li.append(document.createTextNode(text.slice(i + q.length)));
  };

  // ---------------------------------------------------------- випадна панель
  function panel(anchor, { search, onPick, onClose, keyTarget }) {
    if (open) open.close();
    const p = el('div', 'pk-panel');
    p.setAttribute('role', 'listbox');
    let input = null;
    if (search) {
      const box = el('div', 'pk-search');
      input = el('input');
      input.type = 'search';
      input.placeholder = 'Пошук…';
      input.setAttribute('aria-label', 'Пошук у списку');
      box.append(input);
      p.append(box);
    }
    const ul = el('ul');
    const foot = el('div', 'pk-foot');
    p.append(ul, foot);
    document.body.append(p);

    let items = [], active = -1, typed = '', typeTimer = 0;
    const setActive = (i) => {
      if (items[active]) items[active].classList.remove('active');
      active = Math.max(0, Math.min(i, items.length - 1));
      const li = items[active];
      if (li) { li.classList.add('active'); li.scrollIntoView({ block: 'nearest' }); }
    };
    const place = () => {
      const r = anchor.getBoundingClientRect();
      const below = innerHeight - r.bottom, above = r.top;
      const h = Math.min(320, Math.max(below, above) - 16);
      p.style.maxHeight = h + 'px';
      p.style.minWidth = Math.max(r.width, 180) + 'px';
      p.style.left = Math.max(8, Math.min(r.left, innerWidth - p.offsetWidth - 8)) + 'px';
      if (below < 220 && above > below) { p.style.top = ''; p.style.bottom = (innerHeight - r.top + 4) + 'px'; }
      else { p.style.bottom = ''; p.style.top = (r.bottom + 4) + 'px'; }
    };
    const outside = (e) => { if (!p.contains(e.target) && !anchor.contains(e.target)) close(); };
    const onScroll = (e) => { if (!p.contains(e.target)) place(); };
    const onKey = (e) => api.key(e);
    if (keyTarget) keyTarget.addEventListener('keydown', onKey);
    function close() {
      if (!p.isConnected) return;
      p.remove();
      document.removeEventListener('mousedown', outside, true);
      document.removeEventListener('touchstart', outside, true);
      removeEventListener('scroll', onScroll, true);
      removeEventListener('resize', place);
      if (keyTarget) keyTarget.removeEventListener('keydown', onKey);
      anchor.classList.remove('pk-open');
      if (open && open.panel === p) open = null;
      if (onClose) onClose();
    }
    document.addEventListener('mousedown', outside, true);
    document.addEventListener('touchstart', outside, true);
    addEventListener('scroll', onScroll, true);
    addEventListener('resize', place);
    anchor.classList.add('pk-open');

    const api = {
      panel: p, input, close, place,
      render(list, q, empty, selected) {
        ul.textContent = '';
        items = [];
        list.slice(0, MAX).forEach((o) => {
          const li = el('li', 'pk-opt' + (o.muted ? ' muted' : '') + (o.value === selected ? ' selected' : ''));
          li.setAttribute('role', 'option');
          mark(li, o.label, q);
          if (o.sub) li.append(el('small', null, o.sub));
          li.addEventListener('mousedown', (e) => e.preventDefault());
          li.addEventListener('click', () => onPick(o));
          ul.append(li);
          items.push(li);
        });
        foot.textContent = list.length > MAX ? 'Показано ' + MAX + ' з ' + list.length + ' — уточніть пошук' : (list.length ? '' : (empty || 'Нічого не знайдено'));
        foot.hidden = !foot.textContent;
        active = -1;
        const sel = items.findIndex((li) => li.classList.contains('selected'));
        if (sel >= 0) setActive(sel); else if (q && items.length) setActive(0);
        place();
      },
      key(e) {
        if (e.key === 'ArrowDown') { e.preventDefault(); setActive(active + 1); return true; }
        if (e.key === 'ArrowUp') { e.preventDefault(); setActive(active - 1); return true; }
        if (e.key === 'Enter' && items[active]) { e.preventDefault(); items[active].click(); return true; }
        if (e.key === 'Escape') { e.preventDefault(); close(); return true; }
        if (e.key === 'Tab') close();
        // Швидкий перехід за першими літерами (у списках без пошуку)
        if (!input && keyTarget && e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) {
          clearTimeout(typeTimer);
          typed += norm(e.key);
          typeTimer = setTimeout(() => { typed = ''; }, 800);
          const i = items.findIndex((li) => norm(li.textContent).startsWith(typed));
          if (i >= 0) setActive(i);
          e.preventDefault();
          return true;
        }
        return false;
      },
    };
    open = api;
    return api;
  }

  // ---------------------------------------------------------- <select>
  function enhanceSelect(sel) {
    if (sel.multiple || sel.size > 1 || sel.dataset.native != null || sel.closest('.pk')) return;
    const hasEmpty = [...sel.options].some((o) => o.value === '');
    const width = sel.offsetWidth;
    const wrap = el('div', 'pk pk-select');
    const cs = getComputedStyle(sel);
    if (cs.flexGrow !== '0') wrap.style.flex = cs.flex;
    if (cs.maxWidth !== 'none') wrap.style.maxWidth = cs.maxWidth;
    if (sel.style.width) wrap.style.width = sel.style.width;
    sel.parentNode.insertBefore(wrap, sel);
    wrap.append(sel);
    const clear = clearBtn(hasEmpty ? 'Скинути вибір' : '');

    if (touch) {
      // На телефоні — рідний список системи (найзручніший), але з хрестиком
      wrap.classList.add('pk-native');
      if (hasEmpty) wrap.append(clear);
      const sync = () => wrap.classList.toggle('has-value', hasEmpty && sel.value !== '');
      sel.addEventListener('change', sync);
      clear.addEventListener('click', () => { sel.value = ''; fire(sel, 'input'); fire(sel, 'change'); sync(); });
      sync();
      return;
    }

    sel.tabIndex = -1;
    sel.setAttribute('aria-hidden', 'true');
    const btn = el('button', 'pk-btn');
    btn.type = 'button';
    if (sel.getAttribute('aria-label')) btn.setAttribute('aria-label', sel.getAttribute('aria-label'));
    if (width > 40) btn.style.minWidth = 'min(' + Math.min(width, 420) + 'px, 100%)';
    const val = el('span', 'pk-val');
    btn.append(val);
    wrap.append(btn);
    if (hasEmpty) wrap.append(clear);
    btn.disabled = sel.disabled;

    const sync = () => {
      const o = sel.options[sel.selectedIndex];
      val.textContent = o ? o.text : '';
      const empty = !o || o.value === '';
      btn.classList.toggle('placeholder', empty);
      wrap.classList.toggle('has-value', hasEmpty && !empty);
    };
    const set = (v) => {
      if (sel.value === v) return;
      sel.value = v;
      sync();
      fire(sel, 'input');
      fire(sel, 'change');
    };
    sel.addEventListener('change', sync);
    sel.form && sel.form.addEventListener('reset', () => setTimeout(sync));
    sel.addEventListener('invalid', () => { wrap.classList.add('pk-invalid'); btn.focus(); });

    const show = () => {
      if (open && open.panel && wrap.classList.contains('pk-open')) { open.close(); return; }
      const opts = [...sel.options].filter((o) => !o.disabled && !o.hidden).map((o) => ({ value: o.value, label: o.text, muted: o.value === '' }));
      const search = opts.length > 8;
      const api = panel(wrap, {
        search,
        keyTarget: search ? null : btn,
        onPick: (o) => { set(o.value); api.close(); btn.focus(); },
      });
      const draw = (q) => api.render(q ? opts.filter((o) => norm(o.label).includes(q)) : opts, q, null, sel.value);
      draw('');
      if (api.input) {
        api.input.addEventListener('input', () => draw(norm(api.input.value)));
        api.input.addEventListener('keydown', (e) => { if (api.key(e) && e.key === 'Escape') btn.focus(); });
        api.input.focus();
      }
    };
    btn.addEventListener('click', () => { wrap.classList.remove('pk-invalid'); show(); });
    btn.addEventListener('keydown', (e) => {
      if (wrap.classList.contains('pk-open')) return;
      if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(e.key)) { e.preventDefault(); show(); }
    });
    clear.addEventListener('click', () => { if (open) open.close(); set(''); btn.focus(); });
    sync();
  }

  // ---------------------------------------------------------- <input list>
  function enhanceCombo(input) {
    const dl = document.getElementById(input.getAttribute('list'));
    if (!dl || input.dataset.native != null || input.closest('.pk')) return;
    input.removeAttribute('list');
    input.setAttribute('autocomplete', 'off');
    input.setAttribute('role', 'combobox');
    const wrap = el('div', 'pk pk-combo');
    input.parentNode.insertBefore(wrap, input);
    wrap.append(input);
    const clear = clearBtn('Очистити поле');
    const toggle = el('button', 'pk-toggle');
    toggle.type = 'button';
    toggle.tabIndex = -1;
    toggle.setAttribute('aria-label', 'Показати весь список');
    toggle.title = 'Показати весь список';
    wrap.append(clear, toggle);

    const options = () => {
      const seen = new Set();
      return [...dl.options].map((o) => ({ value: o.value, label: o.value, sub: o.label && o.label !== o.value ? o.label : '' }))
        .filter((o) => o.value && !seen.has(o.value) && seen.add(o.value));
    };
    const sync = () => wrap.classList.toggle('has-value', input.value.trim() !== '');
    let api = null;
    const show = (all) => {
      const opts = options();
      if (!opts.length) return;
      const q = all ? '' : norm(input.value);
      const list = q ? opts.filter((o) => norm(o.label).includes(q) || norm(o.sub).includes(q)) : opts;
      // Точний збіг — список не заважає
      if (!all && list.length === 1 && norm(list[0].value) === q) { if (api) api.close(); return; }
      if (!api || !api.panel.isConnected) {
        api = panel(wrap, {
          onPick: (o) => { if (api) api.close(); input.value = o.value; sync(); fire(input, 'input'); fire(input, 'change'); input.focus(); },
          onClose: () => { api = null; },
        });
      }
      api.render(list, q, input.value.trim() ? 'Немає в довіднику — буде збережено як нове значення' : null, input.value);
    };
    input.addEventListener('focus', () => { if (!touch || input.value.trim()) show(false); });
    input.addEventListener('click', () => { if (!api) show(false); });
    input.addEventListener('input', () => { sync(); show(false); });
    input.addEventListener('keydown', (e) => {
      if (api && api.panel.isConnected) { api.key(e); return; }
      if (e.key === 'ArrowDown') { e.preventDefault(); show(true); }
    });
    input.addEventListener('blur', () => setTimeout(() => { if (api && !wrap.contains(document.activeElement)) api.close(); }, 120));
    toggle.addEventListener('mousedown', (e) => e.preventDefault());
    toggle.addEventListener('click', () => { if (api) api.close(); else { input.focus(); show(true); } });
    clear.addEventListener('mousedown', (e) => e.preventDefault());
    clear.addEventListener('click', () => {
      input.value = '';
      sync();
      fire(input, 'input');
      fire(input, 'change');
      input.focus();
    });
    sync();
  }

  const init = (root) => {
    root.querySelectorAll('select').forEach(enhanceSelect);
    root.querySelectorAll('input[list]').forEach(enhanceCombo);
  };
  init(document);
  window.SupportPicker = { init };
})();
