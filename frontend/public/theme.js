// Aplica el tema antes de pintar para evitar el parpadeo. Va en su propio archivo porque la
// política de seguridad de la app no permite scripts escritos dentro del HTML.
(function () {
  var saved = null;
  try { saved = localStorage.getItem('theme'); } catch (e) { /* almacenamiento bloqueado */ }
  var dark = saved ? saved === 'dark' : window.matchMedia('(prefers-color-scheme: dark)').matches;
  document.documentElement.classList.toggle('dark', dark);
})();
