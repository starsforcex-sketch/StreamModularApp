// Cierra carteles de publicidad tapa-video y arranca el reproductor solo.
// Corre en todos los marcos del sitio, igual que en un navegador normal.
(function () {
  var TEXTO_CERRAR = [
    'de acuerdo', 'aceptar', 'acepto', 'ok', 'entendido', 'continuar', 'cerrar',
    'close', 'permitir', 'allow', 'got it', 'i agree', 'agree', 'no gracias',
    'continuar al video', 'ver video', 'reproducir', 'saltar', 'skip', 'skip ad',
    'play', 'reproducir ahora'
  ];

  function visible(nodo) {
    try {
      var caja = nodo.getBoundingClientRect();
      var estilo = window.getComputedStyle(nodo);
      return caja.width > 2 && caja.height > 2 &&
        estilo.visibility !== 'hidden' && estilo.display !== 'none' &&
        parseFloat(estilo.opacity || '1') > 0.05;
    } catch (e) {
      return false;
    }
  }

  function tocar(nodo) {
    try {
      nodo.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
      nodo.click();
    } catch (e) {}
  }

  function cerrarCarteles() {
    var nodos = document.querySelectorAll('a,button,div[role="button"],span[role="button"]');
    for (var i = 0; i < nodos.length && i < 400; i++) {
      var nodo = nodos[i];
      var texto = (nodo.innerText || '').trim().toLowerCase();
      if (!texto || texto.length > 28) continue;
      if (TEXTO_CERRAR.indexOf(texto) === -1) continue;
      if (!visible(nodo)) continue;
      tocar(nodo);
    }
    // Capas a pantalla completa que tapan el video sin ser el player.
    var capas = document.querySelectorAll(
      '[class*="overlay"],[class*="modal"],[class*="popup"],[id*="popup"],[class*="interstitial"]'
    );
    for (var j = 0; j < capas.length && j < 40; j++) {
      var capa = capas[j];
      if (!visible(capa)) continue;
      if (capa.querySelector('video,canvas')) continue;
      var caja = capa.getBoundingClientRect();
      if (caja.width < window.innerWidth * 0.7) continue;
      try { capa.style.display = 'none'; } catch (e) {}
    }
    try { document.body.style.overflow = 'auto'; } catch (e) {}
  }

  function arrancarVideo() {
    var videos = document.querySelectorAll('video');
    for (var i = 0; i < videos.length; i++) {
      var video = videos[i];
      try {
        if (video.paused) {
          var anterior = video.muted;
          video.muted = true;
          var intento = video.play();
          if (intento && intento.catch) {
            intento.catch(function () {});
          }
          setTimeout(function () { video.muted = anterior; }, 1200);
        }
      } catch (e) {}
    }
    var botones = document.querySelectorAll(
      'button.vjs-big-play-button,.jw-icon-display,.play,.player-play,' +
      '[class*="big-play"],[class*="play-btn"],[class*="play-button"],' +
      '[class*="btn-play"],[class*="playicon"],[aria-label*="play" i],[title*="play" i]'
    );
    for (var k = 0; k < botones.length && k < 12; k++) {
      if (visible(botones[k])) tocar(botones[k]);
    }
  }

  // Ningún cartel ni ventana emergente del sitio debe romper el reproductor.
  try { window.open = function () { return null; }; } catch (e) {}

  function pasada() {
    cerrarCarteles();
    arrancarVideo();
  }

  [200, 700, 1400, 2400, 3600, 5200, 7000, 9000].forEach(function (retraso) {
    setTimeout(pasada, retraso);
  });

  try {
    var observador = new MutationObserver(function () { cerrarCarteles(); });
    observador.observe(document.documentElement, { childList: true, subtree: true });
    setTimeout(function () { observador.disconnect(); }, 20000);
  } catch (e) {}
})();
