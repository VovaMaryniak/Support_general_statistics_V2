// ---------- Інструкції: зміст, пошук, прогрес перегляду, збільшення скриншотів ----------
(function () {
  const secs = [...document.querySelectorAll('.guide-sec')];
  const links = [...document.querySelectorAll('.guide-toc nav a')];
  if (!secs.length) return;
  const KEY = 'guide.read';
  const read = new Set(JSON.parse(localStorage.getItem(KEY) || '[]'));
  const bar = document.querySelector('[data-guide-bar]');
  const label = document.querySelector('[data-guide-read]');
  const paint = () => {
    links.forEach((a) => a.classList.toggle('read', read.has(a.hash.slice(1))));
    bar.style.width = Math.round(read.size / secs.length * 100) + '%';
    label.textContent = read.size >= secs.length ? 'Усі розділи переглянуто 🎉' : 'Переглянуто ' + read.size + ' з ' + secs.length;
  };
  const io = new IntersectionObserver((entries) => {
    entries.forEach((e) => {
      if (!e.isIntersecting) return;
      const id = e.target.id;
      links.forEach((a) => a.classList.toggle('active', a.hash === '#' + id));
      if (!read.has(id)) { read.add(id); localStorage.setItem(KEY, JSON.stringify([...read])); paint(); }
    });
  }, { rootMargin: '-20% 0px -60% 0px' });
  secs.forEach((s) => io.observe(s));
  // Останній розділ короткий і може не дійти до середини екрана — зараховуємо, коли догорнули до кінця
  window.addEventListener('scroll', () => {
    if (innerHeight + scrollY < document.documentElement.scrollHeight - 40) return;
    const last = secs[secs.length - 1].id;
    if (!read.has(last)) { read.add(last); localStorage.setItem(KEY, JSON.stringify([...read])); paint(); }
  }, { passive: true });
  paint();

  // Пошук: ховаємо розділи без збігів
  const search = document.querySelector('[data-guide-search]');
  search.addEventListener('input', () => {
    const q = search.value.trim().toLowerCase();
    secs.forEach((s, i) => {
      const ok = !q || s.textContent.toLowerCase().includes(q);
      s.hidden = !ok;
      links[i].hidden = !ok;
    });
  });

  // Збільшення скриншота по кліку
  const box = document.querySelector('[data-guide-lightbox]');
  const big = box.querySelector('img');
  const cap = box.querySelector('span');
  document.querySelectorAll('.guide-fig img').forEach((img) => img.addEventListener('click', () => {
    big.src = img.src;
    cap.textContent = img.closest('figure').querySelector('figcaption')?.textContent || '';
    box.hidden = false;
  }));
  box.addEventListener('click', () => { box.hidden = true; });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') box.hidden = true; });

  document.querySelector('[data-guide-print]')?.addEventListener('click', () => window.print());
})();
