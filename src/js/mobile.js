/* phone only: overflow menu on album pages, expandable player */
(() => {
  const foot = document.querySelector('footer'), small = matchMedia('(max-width:760px)');
  const full = on => foot.classList.toggle('full', on);
  document.addEventListener('click', e => {
    const more = e.target.closest('.more');
    if (more) return void more.parentElement.classList.toggle('open');
    if (!small.matches) return;
    if (e.target.closest('footer .now') && au.src) full(true);
    else if (e.target.closest('#npClose, #lyrBtn, .top .ibtn')) full(false);
  });
})();
