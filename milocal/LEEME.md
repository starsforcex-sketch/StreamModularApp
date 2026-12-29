# Mi Local

Catálogo, precios, stock y caja del día para un local. Funciona sin internet: todo se
guarda en el teléfono (SQLite), sin cuentas ni servidores.

## Qué hace

- **Inicio**: buscador fijo arriba y el catálogo en **grillas de tres productos**. Sin
  filtro se ven todas las categorías una debajo de otra (bajando aparecen las demás con
  sus productos); las categorías se pueden filtrar con las fichas de arriba.
  Tocar un producto lo agrega a la venta; el lápiz abre la ficha para editarlo.
- **Producto**: se carga con foto (cámara o galería), nombre, precio y categoría opcional
  (se elige una de las que ya existen o se escribe una nueva con "Otra categoría").
- **Vender varios productos juntos**: cada "Agregar" suma el producto a la venta en
  curso; abajo queda fija la barra con el total que va sumando. "Ver y cobrar" muestra
  las cantidades, la forma de pago y el total, y cobra todo junto (una sola venta).
  Descuenta el stock de cada producto y queda en la caja del día.
- **Cambio**: al cobrar en efectivo se escribe con cuánto paga el cliente (o se toca el
  billete) y la app muestra el cambio a devolver; avisa si la plata no alcanza.
- **Stock**: dinero vendido en total y ventas registradas; por producto, cuántas unidades
  se registraron, cuántas se vendieron y cuántas quedan (sin sumas globales).
- **Caja**: total del día, separado por forma de pago, ticket promedio, ventas del día y
  los días anteriores: tocando un día se ve cuánto se hizo y qué productos se vendieron.
  Se puede compartir el cierre. Una venta anulada se borra (deja el stock como estaba).
- **Copia de seguridad** (menú ⋮ de la pestaña Stock): guarda un archivo
  `milocal-AAAA-MM-DD.json` con **todo**: productos (fotos, categoría, historial de stock)
  y todas las ventas con sus líneas. Al restaurar queda igual que antes: mismos precios,
  mismo stock, mismas ventas y mismos totales por día. Restaurar dos veces no duplica.

## Detalles

- Precios guardados en centavos (enteros) para que la suma de la caja no arrastre errores.
- Busca sin importar mayúsculas ni acentos ("cafe" encuentra "Café").
- Todo cambio de stock queda en un historial (venta, mercadería, recuento, anulación).
- Las fotos se achican a 900 px y quedan en la carpeta privada de la app.
- Se puede vender aunque el stock figure en 0 (avisa, pero no bloquea).
