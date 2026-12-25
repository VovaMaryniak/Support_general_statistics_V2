// ---------- Календар для полів дати й дати-часу у всій системі ----------
// <input type="date"> і <input type="datetime-local"> отримують поле «дд.мм.рррр» (можна вписати з клавіатури),
// охайний календар українською, швидкі кнопки та хрестик. Оригінальне поле лишається у формі (значення, required,
// автопідтвердження фільтрів працюють як раніше). Щоб лишити звичайне поле, додайте атрибут data-native.
(function () {
  const touch = matchMedia('(pointer: coarse)').matches;
  const MONTHS = ['Січень', 'Лютий', 'Березень', 'Квітень', 'Травень', 'Червень', 'Липень', 'Серпень', 'Вересень', 'Жовтень', 'Листопад', 'Грудень'];
  const MONTHS_GEN = ['січня', 'лютого', 'березня', 'квітня', 'травня', 'червня', 'липня', 'серпня', 'вересня', 'жовтня', 'листопада', 'грудня'];
  const DAYS = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Нд'];
  const TIMES = ['09:00', '10:00', '12:00', '14:00', '16:00', '18:00'];
  let current = null;

  const pad = (n) => String(n).padStart(2, '0');
  const iso = (d) => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
  const parseIso = (s) => {
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(s || '');
    return m ? new Date(+m[1], +m[2] - 1, +m[3]) : null;
  };
  const today = () => { const d = new Date(); d.setHours(0, 0, 0, 0); return d; };
  const same = (a, b) => a && b && a.getTime() === b.getTime();
  const el = (tag, cls, text) => {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  };
  const fire = (node, type) => node.dispatchEvent(new Event(type, { bubbles: true }));
  const ICON_CAL = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/></svg>';
  const ICON_X = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M18 6 6 18M6 6l12 12"/></svg>';
  const ARROW = (d) => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="' + (d < 0 ? 'm15 18-6-6 6-6' : 'm9 18 6-6-6-6') + '"/></svg>';

  /** «26.11.2026», «26.11.26», «26/11/2026», «26112026» (+ «14:30») → {date, time} або null. */
  function parseText(s, withTime) {
    const t = (s || '').trim();
    if (!t) return { empty: true };
    const m = /^(\d{1,2})[.\/\-, ]?(\d{1,2})[.\/\-, ]?(\d{2}|\d{4})(?:[ ,T]+(\d{1,2})[:.](\d{2}))?$/.exec(t);
    if (!m) return null;
    let y = +m[3];
    if (m[3].length === 2) y += 2000;
    const d = new Date(y, +m[2] - 1, +m[1]);
    if (d.getMonth() !== +m[2] - 1 || d.getDate() !== +m[1]) return null;
    let time = null;
    if (m[4] != null) {
      if (+m[4] > 23 || +m[5] > 59) return null;
      time = pad(+m[4]) + ':' + m[5];
    }
    if (withTime && !time) time = null;
    return { date: d, time };
  }

  function enhance(input) {
    if (input.dataset.native != null || input.closest('.dp')) return;
    const withTime = input.type === 'datetime-local';
    const wrap = el('div', 'dp');
    input.parentNode.insertBefore(wrap, input);
    wrap.append(input);
    input.tabIndex = -1;
    input.setAttribute('aria-hidden', 'true');
    const text = el('input', 'dp-text');
    text.type = 'text';
    text.autocomplete = 'off';
    text.inputMode = 'numeric';
    text.placeholder = withTime ? 'дд.мм.рррр гг:хв' : 'дд.мм.рррр';
    text.setAttribute('aria-label', (input.closest('label') && input.closest('label').querySelector('span') || {}).textContent || 'Дата');
    if (touch) text.readOnly = true;
    const clear = el('button', 'dp-clear');
    clear.type = 'button'; clear.tabIndex = -1; clear.title = 'Очистити'; clear.setAttribute('aria-label', 'Очистити');
    clear.innerHTML = ICON_X;
    const cal = el('button', 'dp-cal');
    cal.type = 'button'; cal.tabIndex = -1; cal.title = 'Відкрити календар'; cal.setAttribute('aria-label', 'Відкрити календар');
    cal.innerHTML = ICON_CAL;
    wrap.append(text, clear, cal);

    const value = () => {
      const d = parseIso(input.value);
      return { date: d, time: withTime && input.value.length >= 16 ? input.value.slice(11, 16) : null };
    };
    const show = () => {
      const v = value();
      text.value = v.date ? pad(v.date.getDate()) + '.' + pad(v.date.getMonth() + 1) + '.' + v.date.getFullYear() + (withTime && v.time ? ' ' + v.time : '') : '';
      wrap.classList.toggle('has-value', !!input.value);
      text.disabled = input.disabled;
    };
    const set = (date, time) => {
      let v = '';
      if (date) {
        v = iso(date);
        if (withTime) v += 'T' + (time || defaultTime());
      }
      const min = input.min, max = input.max;
      if (v && min && v < min) v = min.slice(0, v.length);
      if (v && max && v > max) v = max.slice(0, v.length);
      const changed = input.value !== v;
      input.value = v;
      show();
      wrap.classList.remove('dp-invalid');
      if (changed) { fire(input, 'input'); fire(input, 'change'); }
    };
    const defaultTime = () => {
      const v = value();
      if (v.time) return v.time;
      const n = new Date();
      return pad(Math.min(n.getHours() + 1, 23)) + ':00';
    };
    const commitText = () => {
      const p = parseText(text.value, withTime);
      if (p && p.empty) { if (input.value) set(null); return true; }
      if (!p) { wrap.classList.add('dp-bad'); setTimeout(() => wrap.classList.remove('dp-bad'), 600); show(); return false; }
      set(p.date, p.time || (withTime ? defaultTime() : null));
      return true;
    };

    // Маска: крапки ставляться самі
    text.addEventListener('input', (e) => {
      if (e.inputType && e.inputType.startsWith('delete')) return;
      let s = text.value.replace(/[^\d.:\s]/g, '').replace(/\.{2,}/g, '.').replace(/:{2,}/g, ':');
      if (/^\d{3}$/.test(s)) s = s.slice(0, 2) + '.' + s.slice(2);
      else if (/^\d{2}\.\d{3}$/.test(s)) s = s.slice(0, 5) + '.' + s.slice(5);
      else if (/^\d{2}$/.test(s) || /^\d{2}\.\d{2}$/.test(s)) s += '.';
      else if (withTime && /^\d{2}\.\d{2}\.\d{4}\d$/.test(s)) s = s.slice(0, 10) + ' ' + s.slice(10);
      else if (withTime && /^\d{2}\.\d{2}\.\d{4} \d{2}$/.test(s)) s += ':';
      text.value = s.slice(0, withTime ? 16 : 10);
      if (current && current.input === input) {
        const p = parseText(text.value, withTime);
        if (p && p.date) current.go(p.date);
      }
    });
    text.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') { e.preventDefault(); if (commitText() && current) current.close(); }
      else if (e.key === 'ArrowDown' || (e.key === ' ' && touch)) { e.preventDefault(); open(); }
      else if (e.key === 'Escape' && current) { current.close(); show(); }
    });
    // Підтверджуємо введене одразу, щойно фокус пішов (щоб кнопка «Зберегти» вже бачила дату)
    text.addEventListener('blur', (e) => {
      if (current && current.input === input && e.relatedTarget && current.panel.contains(e.relatedTarget)) return;
      commitText();
    });
    text.addEventListener('click', () => { if (!current || current.input !== input) open(); });
    cal.addEventListener('mousedown', (e) => e.preventDefault());
    cal.addEventListener('click', () => { if (current && current.input === input) current.close(); else { if (!touch) text.focus(); open(); } });
    clear.addEventListener('mousedown', (e) => e.preventDefault());
    clear.addEventListener('click', () => { set(null); if (current) current.close(); if (!touch) text.focus(); });
    input.addEventListener('change', show);
    input.addEventListener('input', show);
    input.addEventListener('invalid', () => wrap.classList.add('dp-invalid'));
    input.form && input.form.addEventListener('reset', () => setTimeout(show));
    show();

    // Пара «з — по» в одній формі: підсвічуємо проміжок
    const partner = () => {
      const f = input.form;
      if (!f) return null;
      const pairs = { from: 'to', to: 'from', fromDate: 'toDate', toDate: 'fromDate', fromTime: 'toTime', toTime: 'fromTime' };
      const other = pairs[input.name] && f.querySelector('[name="' + pairs[input.name] + '"]');
      return other ? { el: other, isFrom: input.name.startsWith('from') } : null;
    };

    function open() {
      if (current) current.close();
      const panel = el('div', 'dp-panel');
      panel.setAttribute('role', 'dialog');
      panel.setAttribute('aria-label', 'Календар');
      document.body.append(panel);
      const sel = value().date;
      let view = sel ? new Date(sel.getFullYear(), sel.getMonth(), 1) : new Date(today().getFullYear(), today().getMonth(), 1);
      let mode = 'days';
      const minD = parseIso(input.min), maxD = parseIso(input.max);

      const place = () => {
        const r = wrap.getBoundingClientRect();
        const w = panel.offsetWidth, h = panel.offsetHeight;
        let left = Math.max(8, Math.min(r.left, innerWidth - w - 8));
        let top = r.bottom + 6;
        if (top + h > innerHeight - 8 && r.top - h - 6 > 8) top = r.top - h - 6;
        panel.style.left = left + 'px';
        panel.style.top = Math.max(8, top) + 'px';
      };

      const render = () => {
        panel.textContent = '';
        const head = el('div', 'dp-head');
        const prev = el('button', 'dp-nav'); prev.type = 'button'; prev.innerHTML = ARROW(-1);
        const next = el('button', 'dp-nav'); next.type = 'button'; next.innerHTML = ARROW(1);
        const title = el('button', 'dp-title', mode === 'days' ? MONTHS[view.getMonth()] + ' ' + view.getFullYear() : String(view.getFullYear()));
        title.type = 'button';
        title.title = mode === 'days' ? 'Обрати місяць і рік' : 'Назад до днів';
        prev.title = mode === 'days' ? 'Попередній місяць' : 'Попередній рік';
        next.title = mode === 'days' ? 'Наступний місяць' : 'Наступний рік';
        head.append(prev, title, next);
        panel.append(head);
        prev.onclick = () => { view = mode === 'days' ? new Date(view.getFullYear(), view.getMonth() - 1, 1) : new Date(view.getFullYear() - 1, view.getMonth(), 1); render(); };
        next.onclick = () => { view = mode === 'days' ? new Date(view.getFullYear(), view.getMonth() + 1, 1) : new Date(view.getFullYear() + 1, view.getMonth(), 1); render(); };
        title.onclick = () => { mode = mode === 'days' ? 'months' : 'days'; render(); };

        if (mode === 'months') {
          const grid = el('div', 'dp-months');
          MONTHS.forEach((m, i) => {
            const b = el('button', 'dp-month', m.slice(0, 3) === 'Тра' ? 'Трав' : m.slice(0, 3));
            b.type = 'button';
            b.title = m + ' ' + view.getFullYear();
            const now = today();
            if (i === now.getMonth() && view.getFullYear() === now.getFullYear()) b.classList.add('today');
            if (sel && i === sel.getMonth() && view.getFullYear() === sel.getFullYear()) b.classList.add('selected');
            b.onclick = () => { view = new Date(view.getFullYear(), i, 1); mode = 'days'; render(); };
            grid.append(b);
          });
          panel.append(grid);
        } else {
          const grid = el('div', 'dp-grid');
          DAYS.forEach((d, i) => grid.append(el('span', 'dp-dow' + (i > 4 ? ' we' : ''), d)));
          const start = new Date(view.getFullYear(), view.getMonth(), 1);
          start.setDate(1 - ((start.getDay() + 6) % 7));
          const p = partner();
          const other = p ? parseIso(p.el.value) : null;
          const cur = value().date;
          let lo = null, hi = null;
          if (p && other && cur) { lo = p.isFrom ? cur : other; hi = p.isFrom ? other : cur; }
          const now = today();
          for (let i = 0; i < 42; i++) {
            const d = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i);
            const b = el('button', 'dp-day', String(d.getDate()));
            b.type = 'button';
            b.title = d.getDate() + ' ' + MONTHS_GEN[d.getMonth()] + ' ' + d.getFullYear();
            if (d.getMonth() !== view.getMonth()) b.classList.add('out');
            if ((i % 7) > 4) b.classList.add('we');
            if (same(d, now)) b.classList.add('today');
            if (same(d, cur)) b.classList.add('selected');
            if (lo && hi && d > lo && d < hi) b.classList.add('in-range');
            if (lo && hi && lo < hi && (same(d, lo) || same(d, hi))) b.classList.add(same(d, lo) ? 'range-start' : 'range-end');
            if (other && same(d, other) && !same(d, cur)) b.classList.add('partner');
            if ((minD && d < minD) || (maxD && d > maxD)) b.disabled = true;
            b.onclick = () => {
              set(d, withTime ? defaultTime() : null);
              if (withTime) { view = new Date(d.getFullYear(), d.getMonth(), 1); render(); }
              else close();
            };
            grid.append(b);
          }
          panel.append(grid);
        }

        if (withTime) {
          const row = el('div', 'dp-time');
          row.append(el('span', 'dp-label', 'Час'));
          const t = el('input', 'dp-time-input');
          t.type = 'text'; t.inputMode = 'numeric'; t.placeholder = 'гг:хв'; t.maxLength = 5;
          t.value = value().time || '';
          const applyTime = () => {
            const m = /^(\d{1,2})[:.]?(\d{2})$/.exec(t.value.trim());
            if (!m || +m[1] > 23 || +m[2] > 59) { t.classList.add('bad'); return; }
            t.classList.remove('bad');
            set(value().date || today(), pad(+m[1]) + ':' + m[2]);
            render();
          };
          t.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); applyTime(); } });
          t.addEventListener('change', applyTime);
          row.append(t);
          const chips = el('div', 'dp-chips');
          TIMES.forEach((tm) => {
            const c = el('button', 'dp-chip' + (value().time === tm ? ' on' : ''), tm);
            c.type = 'button';
            c.onclick = () => { set(value().date || today(), tm); render(); };
            chips.append(c);
          });
          row.append(chips);
          panel.append(row);
        }

        const foot = el('div', 'dp-foot');
        const quick = el('div', 'dp-quick');
        const add = (label, fn) => { const b = el('button', 'dp-link', label); b.type = 'button'; b.onclick = fn; quick.append(b); };
        if (withTime) {
          add('Зараз', () => { const n = new Date(); set(today(), pad(n.getHours()) + ':' + pad(n.getMinutes())); close(); });
        } else {
          add('Сьогодні', () => { set(today()); close(); });
          add('Вчора', () => { const d = today(); d.setDate(d.getDate() - 1); set(d); close(); });
        }
        foot.append(quick);
        const right = el('div', 'dp-quick');
        const clr = el('button', 'dp-link muted', 'Очистити'); clr.type = 'button';
        clr.onclick = () => { set(null); close(); };
        right.append(clr);
        if (withTime) {
          const ok = el('button', 'btn btn-sm btn-primary', 'Готово'); ok.type = 'button';
          ok.onclick = () => close();
          right.append(ok);
        }
        foot.append(right);
        panel.append(foot);
        place();
      };

      const outside = (e) => { if (!panel.contains(e.target) && !wrap.contains(e.target)) close(); };
      const onScroll = (e) => { if (!panel.contains(e.target)) place(); };
      const onKey = (e) => { if (e.key === 'Escape') { close(); if (!touch) text.focus(); } };
      function close() {
        if (!panel.isConnected) return;
        panel.remove();
        wrap.classList.remove('dp-open');
        document.removeEventListener('mousedown', outside, true);
        document.removeEventListener('touchstart', outside, true);
        removeEventListener('scroll', onScroll, true);
        removeEventListener('resize', place);
        panel.removeEventListener('keydown', onKey);
        if (current && current.panel === panel) current = null;
      }
      document.addEventListener('mousedown', outside, true);
      document.addEventListener('touchstart', outside, true);
      addEventListener('scroll', onScroll, true);
      addEventListener('resize', place);
      panel.addEventListener('keydown', onKey);
      panel.addEventListener('mousedown', (e) => { if (!e.target.closest('input')) e.preventDefault(); });
      wrap.classList.add('dp-open');
      current = {
        input, panel, close,
        go(d) { if (mode === 'days' && (d.getMonth() !== view.getMonth() || d.getFullYear() !== view.getFullYear())) { view = new Date(d.getFullYear(), d.getMonth(), 1); render(); } },
      };
      render();
    }
  }

  document.querySelectorAll('input[type=date], input[type=datetime-local]').forEach(enhance);
  window.SupportDatePicker = { enhance };
})();
