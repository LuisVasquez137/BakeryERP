# Revisión del huevo — 10 nov 2026

Revisión hecha leyendo los datos reales en Firestore y el código. **No se cambió nada todavía.**
Al final está la lista de cambios propuestos para que decidas cuáles hacer.

---

## 1. Cómo se ingresa una compra de huevo

El huevo es **un solo insumo: "Huevos"**. Cada sucursal tiene su propio saldo de huevos.

Los productos que se venden en caja (**Huevo Unidad**, **Medio Cartón**, **Cartón**) **no tienen
inventario propio**: venden del saldo de huevos de su sucursal.

| Sucursal | Quién gasta ese huevo | Cómo se ingresa la compra |
|---|---|---|
| **Bombero** y **Calvario** (planta con tienda) | Las recetas al cerrar lote **y** la caja, del mismo saldo | Compra del **insumo Huevos**, sucursal Bombero o Calvario |
| **Democracia**, **Almolonga**, **Pacajá** (solo tienda) | Solo la caja | Compra del **insumo Huevos**, sucursal de esa tienda |
| La planta le manda huevo a una tienda | — | **Traslado del insumo Huevos**, nunca del producto "Cartón" |

> **Regla:** el huevo siempre entra como **insumo Huevos, a la sucursal donde se descargó**.
> Cartón y medio cartón son solo la forma de venderlo.

---

## 2. El precio

- La presentación del cartón ("1caja y media" = 18 cartones a **Q601.50**) estaba bien con el
  **precio anterior: Q401 la caja**.
- El precio subió Q6: ahora es **Q407 la caja** (Q814 ÷ 2 cajas). La presentación del insumo
  ("media caja" = 180 huevos a Q203.50) ya tiene ese precio.
- **No hay que corregir nada a mano.** Al capturar la factura con el precio pagado, la
  presentación se actualiza sola.

Costos con Q407 la caja (12 cartones × 30 = 360 huevos):

| Producto | Huevos | Costo | Precio | Ganancia |
|---|---|---|---|---|
| Huevo unidad | 1 | Q1.13 | Q1.50 | 25% |
| Medio cartón | 15 | Q16.96 | Q22.00 | 23% |
| Cartón | 30 | Q33.92 | Q42.00 | 19% |

### ⚠️ Compra de hoy en Calvario (2 cajas, Q814)

- 11:00 entró la compra: **+720 huevos**.
- 11:40 alguien la corrigió: **−720** ("Corrección de la compra a Granja Azul").
- La compra ya no aparece y **Calvario tiene 0 huevos en el sistema**.

**Si esas 2 cajas sí llegaron, hay que volver a ingresar la compra.**

---

## 3. ¿La caja descuenta bien?

**Sí.** Revisé las 36 ventas de huevo en el Kardex: el cartón baja 30, el medio cartón 15 y la
unidad 1.

Pero hay dos fallas:

### a) No existe "media docena"
Si la venden, hay que crear un producto ligado al insumo Huevos que baje 6 por venta. Hoy la
cajera tendría que cobrar 6 unidades sueltas.

### b) Huevo unidad y medio cartón se venden con costo Q0
No tienen costo de compra propio y la caja no lo calcula a partir del cartón. En los reportes
salen con **100% de ganancia**.

Ventas de los últimos 21 días:

| Sucursal | Producto | Vendidos | Cobrado | Costo registrado |
|---|---|---|---|---|
| Bombero | Cartón | 23 | Q966.00 | Q601.50 (algunos sin costo) |
| Bombero | Medio cartón | 7 | Q154.00 | **Q0** |
| Bombero | Unidad | 1 | Q1.50 | **Q0** |
| Democracia | Cartón | 11 | Q466.00 | Q233.92 (solo 7 con costo) |
| Democracia | Medio cartón | 1 | Q22.00 | **Q0** |
| Almolonga | Cartón | 1 | Q42.00 | Q33.42 |
| Almolonga | Medio cartón | 1 | Q22.00 | **Q0** |
| **Total** | | **45** | **Q1,673.50** | **≈ Q835** (el real ronda Q1,340) |

---

## 4. Duplicados e inventario fantasma

### a) Dos entradas para el mismo huevo de Granja Azul

Al capturar la factura aparecen las dos:

| Dónde está | Presentación | Precio |
|---|---|---|
| Insumo **Huevos** | media caja (180 huevos) | Q203.50 |
| Producto **Cartón de Huevos** | 1caja y media (18 cartones) | Q601.50 |

Las dos caen al mismo saldo de huevos, así que **no duplican el stock**, pero confunden y cada
una lleva su propio precio.
**Lo correcto:** dejar las presentaciones **solo en el insumo Huevos** y quitárselas al Cartón.

Además hay un proveedor viejo llamado **"Huevos" (Don Justo)** sin nada asignado: se puede
desactivar.

### b) Lo serio: al cartón le quedó inventario como si fuera pan

Al arrancar el POS se cargaron cartones como **producto terminado** (Democracia, Bombero,
Almolonga; en Calvario también entró una compra del 27 oct como producto). Ese inventario sigue
vivo:

| Sucursal | Cartones "fantasma" |
|---|---|
| Bombero | 6.5 |
| Calvario | 8 |
| Democracia | 0 |
| Almolonga | 0 |

Y causa tres problemas:

1. **Sale en el conteo de pan de la noche.** Como la venta baja el insumo y no ese inventario,
   cada noche "faltan" cartones y se anotan como **merma Desconocido/Otro**
   (ej.: Bombero −8 el 30 oct, Democracia −10 el 3 nov). **Es merma falsa.**
2. **Los traslados del 9 nov movieron "cartones", no huevos**
   (Democracia → Calvario, Bombero → Almolonga → Calvario). El saldo de huevos de esas
   sucursales no cambió.
3. **Democracia tiene −285 huevos**: nunca entró huevo como insumo ahí, solo se ha vendido.

Saldo actual del insumo Huevos por sucursal:

| Sucursal | Huevos en sistema |
|---|---|
| Bombero | 142 |
| Calvario | 0 (ver compra de hoy) |
| Democracia | **−285** |
| Almolonga | 0 |
| Pacajá | sin registro |

---

## 5. Cómo agregar al nuevo proveedor de huevos

1. **Proveedores → Nuevo proveedor**
   Nombre, vendedor, teléfono y plazo de pago (0 si es de contado).

2. **Insumos → Huevos → "Agregar presentación de compra"**
   - Proveedor: el nuevo
   - Descripción: `Caja 12 cartones`
   - Unidad: **unidad**
   - Cantidad por presentación: **360**
   - Precio: lo que cobra por caja
   - Si también vende por media caja, otra presentación de **180**.

3. **Al comprarle:** en la factura eliges el proveedor, sale "Huevos – Caja 12 cartones", pones
   cuántas cajas y **la sucursal donde se descargó**.

> **Atajo:** si en plena factura agregas Huevos con ese proveedor, la app crea la presentación
> ahí mismo, sin pasar por el paso 2.

> **Importante:** aunque cambies de proveedor, **el huevo sigue siendo el mismo insumo**.
> No crees otro "Huevos" ni presentaciones en el Cartón. Así el saldo de cada sucursal no se
> parte en dos y la caja sigue vendiendo igual.

---

## 6. Cambios propuestos — para decidir

Marca los que quieras hacer.

### Datos (te muestro vista previa y saco respaldo antes de aplicar)

- [ ] **D1.** Quitarle la presentación "1caja y media" al producto Cartón y dejar en el insumo
      Huevos: **Caja 12 cartones (360) Q407** y **Media caja (180) Q203.50**.
- [ ] **D2.** Poner en cero el inventario fantasma del Cartón (Bombero 6.5, Calvario 8).
- [ ] **D3.** Contar el huevo físico en cada sucursal y cargarlo como ajuste del insumo Huevos.
      Esto corrige Democracia (−285) y los traslados del 9 nov. *Necesito el conteo de cada
      sucursal.*
- [ ] **D4.** Volver a ingresar la compra de hoy de Calvario (2 cajas, Q814), si sí llegó.
- [ ] **D5.** Desactivar el proveedor viejo "Huevos" (Don Justo).
- [ ] **D6.** (Opcional) Ponerle costo a las ventas viejas de huevo que quedaron en Q0, para que
      los reportes de ganancia de estas semanas salgan bien.

### Código (para que no vuelva a pasar)

- [ ] **C1.** Que el **conteo de pan de la noche** no muestre los productos de huevo
      (se acaba la merma falsa).
- [ ] **C2.** Que los **traslados** no ofrezcan el Cartón como producto; en su lugar se traslada
      el insumo Huevos.
- [ ] **C3.** Que la **caja tome el costo del insumo** (Q1.13 × huevos vendidos), así la unidad y
      el medio cartón dejan de salir con costo Q0 y el costo sigue solo al precio de la última
      compra.

### Catálogo

- [ ] **P1.** Crear el producto **"Media docena"** (6 huevos). *Precio de venta: ______*
