# Tienda en línea

Prototipo de tienda en línea donde los usuarios consultan artículos y los compran mediante un carrito.

## Language

**Usuario**:
Persona registrada en la tienda que puede tener un carrito y comprar artículos.
_Avoid_: Cliente, cuenta

**Artículo**:
Producto del catálogo, con nombre, descripción, precio y fotos.
_Avoid_: Producto, item

**Carrito**:
Conjunto de artículos, cada uno con una cantidad, que un Usuario aún no ha comprado.
_Avoid_: Cesta, carrito_compra

**Compra**:
Acción de finalizar el Carrito de un Usuario, que descuenta las Existencias y vacía el Carrito.
_Avoid_: Pedido, orden

**Existencias**:
Cantidad disponible de un Artículo para comprar.
_Avoid_: Stock, inventario
