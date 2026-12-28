# Versiones de StreamModular

Cada versión queda anclada con una etiqueta de git (`v2.1`, `v2.2`, …). Para volver a
una anterior alcanza con pedirlo: se hace `git reset --hard <etiqueta>` y la app vuelve
tal cual estaba, código y APK incluidos.

## 2.3 — captura que aguanta emergentes

| | |
|---|---|
| Etiqueta | `v2.3` |
| Fecha | 28-12-2026 |
| APK | `apk/streammodular-prueba.apk` · 6.360.011 B |
| md5 | `885841f89b3fe77de39d8105245cc602` |

- Las ventanas emergentes ya no secuestran la página del reproductor: se abren en una
  WebView aparte, colgada detrás y vigilada (`setSupportMultipleWindows`).
- Navegación hacia publicidad conocida: se cancela y se sigue tocando el play en la
  página del reproductor.
- Si una emergente igual saca la página del embed, el motor **vuelve solo** (lo que se
  hacía a mano con "retroceder") y vuelve a tocar, hasta 6 vueltas.
- Ronda de 5 toques reales en distintos puntos del player en vez de 3 en el centro.
- Las capas de anuncio a pantalla completa quedan transparentes y ocultas, sin tocar el
  iframe del reproductor, así el toque llega al botón de play.
- Tope de espera más largo (20 s + 10 s) porque ahora hay varias vueltas; sigue cortando
  en cuanto aparece el m3u8.

## 2.2 — arranca limpio

| | |
|---|---|
| Etiqueta | `v2.2` |
| Fecha | 28-12-2026 |
| APK | `apk/streammodular-prueba.apk` · 6.360.011 B |
| md5 | `1dccc2e92bd82b061114f0172d0ed98f` |

- La app **no trae ninguna planilla activada**: Inicio arranca vacío y se pega el JSON
  propio desde Configuración.
- Se quitó el refresco automático de planillas incluidas (`PlantillasIncluidas`) y la
  copia de `/planes` a los assets del APK. La carpeta `/planes` queda sólo como
  referencia y plantilla.
- Limpieza de una sola vez al actualizar: borra los módulos que las versiones anteriores
  instalaban de fábrica, así también queda limpia la instalación existente.

## 2.1 — base de trabajo

| | |
|---|---|
| Etiqueta | `v2.1` |
| Fecha | 28-12-2026 |
| APK | `apk/streammodular-prueba.apk` · 6.362.307 B |
| md5 | `32dc24daf05b1ee79599c4361272459a` |
| Firma (SHA-256) | `10:F8:2A:C4:9A:B8:9C:10:3F:9C:D5:70:A7:25:A4:CB:4C:7E:F2:3D:14:72:D2:E5:EE:5C:AD:53:E2:11:C4:8E` |

Qué incluye:

- Atrae la lista de capítulos fuera del hilo de la pantalla y la muestra apenas se lee
  (sin esperar la resolución de servidores).
- Atrás: la ficha se abre y se cierra con un solo estado del ViewModel, y atiende su
  propio botón de retroceder.
- El motor invisible (WebView de extracción) se cuelga **detrás** de la app y se
  descolga siempre: ya no tapa ni se come los toques.
- Inicio con una sola lista, sin divisiones Películas/Series.
- Texto de las páginas sin entidades HTML (`&iacute;`, `&nbsp;`) ni acentos rotos.
- Cancelación real de las corrutinas (`intentarSeguro`) y sin fugas de WebView.
- Firma fija: las actualizaciones se instalan encima de la versión instalada.

## Cómo sigue

- Cada tanda de cambios sube la versión: 2.2, 2.3, …
- Si una versión nueva no gusta, se regresa a la etiqueta anterior y se sigue desde ahí.

## Notas para no repetir errores

- **Firma fija**: si se borra `firma/streammodular.p12` o se regenera, la clave cambia y
  Android rechaza instalar la nueva versión encima (hay que desinstalar una vez).
- **No colgar WebViews adelante de la interfaz**: van detrás y se descolgan al terminar.
  Cuando quedaban adelante se comían los toques de la barra superior.
- **No cargar el sitio en el hilo principal**: la pantalla se congela y ningún botón
  responde hasta que termina.
