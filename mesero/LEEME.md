# Mesero

App para tomar pedidos en un restaurante: **menú con complementos** y **pedidos por mesa**.

## Cómo se usa

1. **Mesas** (pantalla de entrada). Todas las mesas en grilla de tres. Cada tarjeta dice si
   está libre u ocupada, cuánto lleva y cuántos platos. Tocás una mesa y se abre su pedido.
   Arriba a la derecha (⋮) se agregan o se quitan mesas (vienen 12).
2. **Pedido de la mesa**. "Agregar plato" abre el menú con buscador y categorías. Al elegir
   un plato se pide cantidad, **complementos** (extras con precio, ej. queso +L 10) y una
   **nota** ("sin cebolla", "bien cocido"). En la lista se puede subir/bajar la cantidad o
   borrar la línea. Arriba y abajo siempre se ve el total de la mesa.
3. **Cobrar la mesa**. Se elige la forma de pago (efectivo, transferencia o tarjeta), la mesa
   queda libre y el cobro entra a la caja del día.
4. **Menú**. Los platos agrupados por categoría, con **el precio grande** (para no tener que
   preguntarlo), foto y edición al tocar la fila. "＋ Plato" carga uno nuevo: foto de cámara o
   galería, nombre, precio y categoría. Abajo está la lista de **complementos** con su precio,
   que se pueden agregar, editar y borrar.
5. **Caja**. Total del día, separado en efectivo / transferencia / tarjeta, las mesas cobradas
   con su detalle (platos, complementos y notas), lo más vendido y los días anteriores.
   El botón de compartir manda el cierre por WhatsApp.

Arriba a la derecha del Menú (⋮) están las dos opciones de la copia de seguridad:
**guardar** (un archivo JSON con menú, complementos y mesas cobradas) y **restaurar**.

Todo queda en el teléfono (SQLite). No necesita internet ni cuentas.
La mesa que está abierta se recuerda aunque se cierre la app.

## Ficha técnica

- Paquete `com.mesero.app`, versionName 1.0, versionCode 1.
- Firma fija: `firma/mesero.p12` (alias `mesero`, clave `mesero2026`).
- Compose BOM 2024.12.01, coil 2.7.0, minSdk 26, targetSdk 35.
- Precios en centavos (`Long`), se muestran como `L 1,234.50`, moneda lempira.
- Workflow `.github/workflows/build-mesero.yml` → publica `apk/mesero.apk`.

## Si la app se cierra

La app anota por dónde iba en `files/bitacora.txt` y, si se cerró sola, guarda el motivo en
`files/ultimo-error.txt`. Al abrirla de nuevo muestra ese motivo en una pantalla simple (sin
Compose), con un botón **Copiar** para mandarlo y otro para seguir igual.

- Versión 1.0.2 (versionCode 3): arreglada la consulta de la caja que cerraba la app al abrir.
  La pantalla de error y la bitácora (1.0.1) quedan por si aparece otra falla.
