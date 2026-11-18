# Ganancia real y Tesorería: propuesta (1 nov 2026)

Objetivo: desde noviembre saber **cuánto gana la empresa**, **qué sucursal gana o pierde**, el
**costo real por producto** (con mano de obra y gastos) y **dónde está el dinero** (banco, caja
general, cada gaveta).

---

## 1. Las gráficas de octubre no son un error, pero confunden

En el inicio, "Mes" significa **los últimos 30 días**, no el mes del calendario
(`HomeDashboard.kt:106`). Hoy 1 de noviembre te muestra del 3 de octubre al 1 de noviembre.

**Propuesta:** cambiarlo a **mes en curso** (del 1 de noviembre a hoy) y compararlo contra los
mismos días de octubre. Es un cambio chico.

---

## 2. Ya tienes más de lo que crees

Ya están hechas (sin probar con datos reales):

| Pantalla | Qué responde |
|---|---|
| **Resultado por sucursal** | Ventas − pan recibido − gastos − planilla − su parte del reparto = **aporte** de cada tienda. Las plantas salen aparte y los gastos generales en su propio renglón. Si las columnas no suman lo mismo que la empresa, la pantalla lo marca en rojo. Ya responde "¿Pacajá pierde?". |
| **Costo por producto** | La materia prima de la receta. |
| **Costo estándar** | Materia prima + gastos de planta y mano de obra por kg de masa. Es el **costo real por producto** con mano de obra incluida. |
| **Costo de reparto** | Sueldo del piloto + gastos del camión, repartido entre tiendas por entregas. |
| **Costos fijos → "Anotar los del mes"** | Convierte la lista de costos fijos en gastos del mes. |
| **Centro de costo en gastos** | Generales / Reparto / Planta / Tienda / Local compartido. |
| **Depósitos al banco** | Con boleta, desde el cierre de caja. |

### Pero: estos reportes dan números falsos si los datos están incompletos

- El costo estándar de **noviembre** se calcula con los gastos y la planilla de **octubre**, y
  octubre **no tiene los gastos fijos**. El pan saldría más barato de lo que cuesta.
- **Noviembre es el primer mes completo.** Su costo real se podrá usar desde **diciembre**.

---

## 3. Lo que de verdad falta: Tesorería

Hoy el sistema sabe **cuánto ganas**, pero no **dónde está el dinero**. Elegir "Caja general /
dueño" al pagar es solo una etiqueta y no lleva saldo.

El módulo que falta, al estilo de Odoo, es **Tesorería**:

### 3.1 Cuentas de dinero con saldo
- Cada **cuenta de banco**.
- La **Caja general** (el efectivo que guardas tú o la oficina).
- Las **gavetas** de cada sucursal (ya existen).

### 3.2 Cada movimiento sale de una cuenta y entra a otra

```
venta                 → gaveta de la sucursal
cierre de caja        → depósito al banco (ya existe, pero hoy no suma al banco)
pago de factura/gasto → elige de qué cuenta sale (banco, caja general, gaveta)
planilla              → sale del banco
traslado              → banco ↔ caja general
```

### 3.3 Tu sueldo y tus retiros, separados

- **Sueldo del dueño**: un monto fijo al mes. **Es gasto** general, porque si no estuvieras
  habría que pagarle a alguien para hacer tu trabajo. Si no se anota, el negocio se ve más
  rentable de lo que es.
- **Retiro de ganancias**: lo que sacas además del sueldo. **No es gasto**, es repartir lo ya
  ganado. Se anota aparte y no afecta el resultado de ninguna sucursal.

Así dejas de tocar el dinero de la empresa sin que se pierda el rastro.

### 3.4 Saldo de apertura y conciliación
- **Saldo de apertura al 1 de noviembre** de cada cuenta.
- **Conciliación**: comparar el saldo del sistema contra el estado de cuenta del banco.

### 3.5 Resultado: una pantalla que dice

```
Banco Industrial        Q  xx,xxx
Banrural                Q  xx,xxx
Caja general            Q   x,xxx
Gavetas (5 sucursales)  Q   x,xxx
─────────────────────────────────
Dinero disponible       Q  xx,xxx
Por pagar a proveedores Q  -x,xxx   (cuentas por pagar ya existen)
Créditos por cobrar     Q   x,xxx
```

### 3.6 Advertencia: ganancia ≠ dinero en el banco

Puedes ganar y tener poco dinero (compraste inventario, pagaste deudas, hay créditos sin
cobrar), o al revés. Por eso conviene tener **dos reportes**:

- **Estado de resultados**: ¿gané este mes?
- **Flujo de dinero**: ¿dónde está el dinero y por dónde salió?

---

## 4. Orden recomendado

### Mañana (operación, sin código): lo que más importa para que noviembre sirva
1. Anotar los **saldos al 1 de noviembre**: cuánto hay en cada banco, en efectivo tuyo o de la
   Caja general y el fondo de cada gaveta.
2. Cargar la lista de **Costos fijos**: renta, luz, agua, internet, contador, tu sueldo, cuotas
   de préstamos y vehículo, cada uno con su centro de costo.
   - Regla: lo que entra por factura de proveedor **no** va en Costos fijos, o se cuenta dos veces.
3. Revisar que cada **colaborador** tenga salario, prestaciones y "a quién se le carga" su
   sueldo, incluido el piloto en Reparto.
4. Desde mañana, **todo gasto se anota en el sistema**, aunque sea con la compra rápida.

### Semana 1 (código)
- Gráfica del **mes en curso**.
- **Tesorería fase 1**: cuentas, saldos, transferencias, depósitos que suman al banco, pagos que
  eligen cuenta, tu sueldo y tus retiros.

### Semana 2
- **Gastos fijos con fecha de pago**: aparecen como "por pagar" en el mes y se pagan desde una
  cuenta.
- **Planilla del mes pagada desde el sistema**. Hoy casi no se registra y se usa el salario base.

### Semana 3
- **Estado de resultados** de la empresa por mes.
- Tablero del dueño **"¿cómo voy?"** con el **punto de equilibrio**: cuánto hay que vender al
  día para cubrir los gastos fijos y si vas arriba o abajo.

### Después
- Conciliación bancaria.
- Depreciación de activos fijos (horno, camión).
- Presupuesto contra real.

---

## 5. Preguntas para diseñar Tesorería

Contesta debajo de cada una.

**1. ¿Cuántas cuentas de banco usa la empresa? ¿Alguna es personal tuya?**
(nombre del banco y para qué se usa cada una)

> Respuesta: Solo tengo una cuenta bancaria, del BAC y normalmente casi solo ingresa alli lo de las ventas del POS, es una cuenta personal no de la empresa pero solo tomo ese dinero para pagar facturas regularmente, la verdad la mayoria de dinero la tengo en caja general no en los bancos.

**2. ¿Existe físicamente una "caja general"?** Es decir, efectivo que no está en ninguna gaveta
y que guardas tú o la oficina. ¿Quién la maneja?

> Respuesta: asi es, es donde mas guardo dinero

**3. ¿Cuánto te vas a poner de sueldo, y desde qué cuenta te lo pagarías?**

> Respuesta: si quiero ponerme sueldo pero lo quiero poder configurar en el sistema por si cambia, es de caja general

**4. ¿Empiezo con el cambio de la gráfica al mes en curso?** (rápido, independiente de lo demás)

> Respuesta: si empieza

**5. ¿Estás de acuerdo con el orden de la sección 4, o quieres adelantar algo?**

> Respuesta: si esta bien pero me parece mucho tiempo 3 semanas, lo quiero trabajar cuanto antes

---

## 6. Avance (1 nov 2026)

- **Gráfica del mes: HECHA.** "Mes" ahora es del 1 a hoy, comparado contra los mismos días del
  mes pasado (el 31 de marzo se compara contra febrero completo). Compila y tiene pruebas.
  Hoy 1 de noviembre la línea no se dibuja porque el mes tiene un solo día; desde mañana sí.
  Falta instalarla en el teléfono.

---

## 7. Diseño de Tesorería fase 1 (según tus respuestas)

Lo que me dijiste cambia el diseño así:
- Hay **dos lugares de dinero**: la **Caja general** (la mayor parte) y la **cuenta BAC** (entra
  lo del POS, de ahí se pagan facturas).
- La BAC es **personal**, pero el negocio la usa como suya.
- Tu **sueldo sale de Caja general** y el monto se tiene que poder cambiar.
- Quieres ir **rápido**: menos de 3 semanas.

### 7.1 Cuentas

| Cuenta | Qué es | Cómo sabe su saldo |
|---|---|---|
| **Caja general** | Efectivo que guardas tú | Saldo de apertura + entradas − salidas |
| **BAC** | Tu cuenta (uso del negocio) | Saldo de apertura + entradas − salidas, y se compara con la app del banco |
| **Gavetas** | Las cajas de cada sucursal | Ya existe (cuadre de turno) |

### 7.2 De dónde salen los movimientos: casi todo AUTOMÁTICO

La idea es que **nadie tenga que anotar dos veces**. Lo que ya se anota hoy mueve las cuentas solo:

| Lo que ya pasa hoy | Mueve |
|---|---|
| Retiro al cerrar caja (no va al banco) | **+ Caja general** |
| Depósito al banco con boleta | **+ BAC** |
| Ventas con tarjeta y transferencia | **+ BAC** |
| Gasto o compra pagada "Caja general / dueño" | **− Caja general** o **− BAC** (se pregunta cuál) |
| Abono a factura de proveedor | **− Caja general** (efectivo) o **− BAC** (transferencia/cheque) |
| Ingreso a una gaveta "desde caja general" | **− Caja general** |

Y lo **nuevo** que se anota a mano en la pantalla de Tesorería:

| Movimiento nuevo | Efecto | ¿Afecta la ganancia? |
|---|---|---|
| **Pagar mi sueldo** | − Caja general | **Sí**, gasto general |
| **Retiro del dueño** (lo que sacas además del sueldo) | − Caja general o − BAC | **No**, es reparto de ganancia |
| **Aporte del dueño** (pones dinero tuyo) | + Caja general o + BAC | No |
| **Traslado** BAC ↔ Caja general (sacaste del cajero, depositaste) | − una, + otra | No |
| **Comisión / cargo del banco** | − BAC | Sí, gasto general |
| **Arqueo** (contaste y no cuadra) | Ajusta la diferencia | Sí, se ve como faltante/sobrante |

### 7.3 Tu sueldo configurable

- En **Costos fijos** ya se puede tener un renglón "Sueldo del dueño" (Generales). Lo cambias
  ahí cuando quieras.
- El botón **"Pagar mi sueldo"** toma ese monto, lo saca de Caja general y lo anota como gasto
  general del mes (una vez por mes, sin duplicar).
- Desde ahí, **todo lo demás que saques es "Retiro del dueño"**. Al final del mes ves:
  "Ganancia Q X — Retiraste Q Y — Quedó en el negocio Q X − Y".

### 7.4 La BAC personal: una sola regla

Como la cuenta es tuya, a veces pagarás cosas personales con ella. **Regla:** todo lo que salga de
la BAC y no sea del negocio se anota como **Retiro del dueño**. Si no, la BAC del sistema no cuadra
con la del banco, y eso lo detecta la comparación semanal.

(A futuro conviene abrir una cuenta a nombre del negocio, pero no es necesario para empezar.)

### 7.5 El riesgo principal: la Caja general

Es donde está la mayor parte del dinero y nadie la cuadra hoy. Recomiendo:
- **Contarla una vez por semana** (por ejemplo, domingo) con el botón **Arqueo**: escribes lo que
  hay, el sistema dice cuánto debería haber y la diferencia queda anotada.
- Los primeros arqueos van a salir con diferencia porque hay cosas que hoy no se anotan. Eso es
  útil: te dice qué te falta anotar.

### 7.6 Lo que tienes que hacer mañana antes de abrir

1. **Contar la Caja general** y anotar el monto: ese es su saldo de apertura.
2. **Ver el saldo de la BAC** en la app del banco: ese es su saldo de apertura.
3. Desde ese momento, cualquier dinero que entre o salga de esas dos, anotarlo (aunque sea en
   papel hasta que la pantalla esté lista: luego se pasa).

### 7.7 Tiempos (rápido)

- **Tesorería fase 1** (cuentas, saldos de apertura, movimientos automáticos de la tabla 7.2,
  sueldo, retiro, aporte, traslado, comisión, arqueo): es lo siguiente que hago.
- **Gastos fijos "por pagar" + planilla pagada** y **Estado de resultados + punto de equilibrio**
  van justo después, sin esperar semanas: depende de qué tan rápido pruebes cada parte.

---

## 8. Decisiones rápidas para arrancar Tesorería

Contesta debajo de cada una (mi recomendación va primero).

**A. Retiro al cerrar caja → Caja general.** ¿Suma **automático** a Caja general al cerrar, o
prefieres que quede **"en camino"** hasta que tú confirmes que lo recibiste (como la boleta del
banco)?
Recomiendo **"en camino" hasta que lo confirmes**: es el momento en que el dinero pasa de la
cajera (o del piloto) a ti, y es justo donde se pierde dinero sin que nadie lo vea.

> Respuesta:Probemos en camino, vamos a ver como nos va

**B. Ventas con tarjeta.** El banco te deposita la tarjeta **descontando la comisión** y unos
días después. Recomiendo, para empezar, sumar a la BAC el **total vendido** el día de la venta, y
la comisión anotarla con el movimiento "Comisión del banco" cuando revises el estado de cuenta.
¿Te parece, o el BAC te deposita la tarjeta en otra cuenta?

> Respuesta:si me parece asi, la verdad deposita ya descontando la comision pero no estoy seguro donde, se me olvido que tambien tenemos otra cuenta BI (que se reciben pagos ZIGI) y tambien otra cuenta del Banrural, alli se deposita a veces tambien, se me olvido eso, las transferencias a veces son  Zigi y otras veces depositan a BAC

**C. ¿Quién más puede ver y mover la Caja general y la BAC?** Recomiendo **solo tú** (permiso
nuevo, ni administradores lo tienen por defecto).

> Respuesta: Solo yo y mi esposa que tambien esta como Owner

**D. ¿Quién recoge el retiro de cada sucursal?** (tú, el piloto, la encargada lo lleva…) Lo
necesito para la pregunta A.

> Respuesta: Normalmente cuadro yo al final del dia y me llevo el dinero a caja general pero a veces pedimos que depositen y que el resto del dinero quede de caja inicial para el otro dia


---

## 9. Tesorería fase 1: HECHA (1 nov 2026, sin probar en dispositivo)

Inicio → Administración → **Tesorería** (permiso `MANAGE_TREASURY`, sensible; el OWNER lo tiene
siempre, así que tú y tu esposa entran sin configurar nada).

### Qué hace
- **Cuentas**: Caja general (efectivo) y cada banco (BAC, BI Zigi, Banrural…). Al crearla se
  escribe lo que hay **en ese momento**; cuenta desde ese instante (`openingDate` = la hora exacta,
  no el inicio del día: si la creas en la noche después de recoger los retiros, no se cuentan dos
  veces).
- **Saldo** = apertura + movimientos desde la apertura. No se guarda: se suma (`accountBalance`).
- **En camino**: los retiros al cerrar caja (no los depósitos al banco) desde que abriste la caja
  general. Botón **Recibí**: eliges dónde lo guardas y cuánto llegó; si llegó distinto, pide
  motivo y queda la diferencia a la vista. Id fijo `retiro_{turno}`: no se cuenta dos veces.
- **Mi sueldo**: monto mensual configurable (`treasurySettings/main`). **Pagar sueldo de
  {mes}** saca el dinero de la cuenta elegida y crea el gasto del mes (Generales, Planilla) con id
  fijo `sueldo_dueno_{YYYY-MM}`, así sale en el reporte financiero y en "Por sucursal".
- **Anotar**: Retiro del dueño, Aporte del dueño, Comisión del banco, Otro ingreso, Otro egreso
  (hoy / ayer / anteayer) y **Traslado entre cuentas** (dos renglones con el mismo `transferId`).
- **Arqueo** (tocar una cuenta → Contar): escribes lo que hay; la diferencia queda como movimiento.
- Borrar un movimiento: el traslado se borra completo, el sueldo borra también su gasto, el retiro
  recibido vuelve a "en camino".

### Datos
`moneyAccounts/{id}`, `treasuryMovements/{id}` (planas, monto con signo), `treasurySettings/main`.
Reglas: solo `MANAGE_TREASURY` lee o escribe esas tres (`isTreasury` en `firestore.rules`).
**La regla todavía no está publicada**: mientras tanto cualquiera del personal podría leerlas por la
regla general.

### Lo que todavía NO entra solo (fase 1b, siguiente)
Hasta que esté, **anótalo a mano con "Otro egreso / Otro ingreso"** o la cuenta no cuadra:
- Compras y gastos pagados de "Caja general / dueño" → elegir de qué cuenta salió.
- Abonos a facturas de proveedor → de qué cuenta.
- Depósitos al banco con boleta → a qué banco entró.
- Ventas con tarjeta y transferencia → a qué banco (transferencia: la cajera elige Zigi o BAC).
- "Ingreso desde caja general" a una gaveta → sale de la caja general.
- Retiros a medio turno (no al cierre).

Cuando la fase 1b esté, esos movimientos se calcularán solos **desde el 1 de noviembre**, así que
lo anotado a mano de esos tipos habrá que borrarlo para no contarlo dos veces (la pantalla lo dirá).

### Mañana
1. Antes de recoger nada: Tesorería → **Agregar caja general** con lo que contaste.
2. **Agregar cuenta de banco** para BAC, BI (Zigi) y Banrural con el saldo de cada app.
3. **Cambiar** en "Mi sueldo" y, cuando te lo pagues, **Pagar sueldo de noviembre**.
4. Al cerrar el día, los retiros aparecen en **En camino** → **Recibí**.

---

## 10. Propuesta: más automático (1 nov 2026, después de la fase 1)

Lo que pediste:
1. Los cierres que haces **tú** entran solos a la Caja general, sin "Recibí".
2. Si alguien lleva dinero al banco, que elija **a qué banco y a qué cuenta**.
3. Un módulo **Cuentas bancarias** con el banco y el número de cada cuenta.
4. Al pagar una factura en Compras, elegir de una lista: Caja general o una de las cuentas.
   Si se paga desde la caja chica (gaveta), no se pregunta nada.
5. La comisión de cada **POS del BAC**, por sucursal, **editable**: cada terminal puede cobrar
   distinto.

La idea de fondo: **la pregunta "¿de dónde salió el dinero?" se hace UNA vez, en el documento
donde ya estás** (la factura, el depósito, el cobro), y la Tesorería se calcula sola. Nada se anota
dos veces.

### 10.1 Cierre de caja → Caja general, solo

- Si quien cierra la caja eres **tú o tu esposa** (por usuario, o por PIN si tu ficha de
  colaborador está ligada a tu usuario), el retiro del cierre **entra directo a la Caja general**.
  No aparece en "En camino".
- Si cierra **otra persona** y retira dinero, ese sí queda **"En camino"** hasta que lo recibas.
  Así el control no se pierde cuando no estás tú.
- Si al cerrar se elige **depositar al banco**, no va a la Caja general: va al banco (10.2).

**Recomiendo esto en vez de "todo retiro entra solo"**: si una noche cierra la encargada, el
dinero no queda dado por recibido sin que lo hayas tenido en la mano.

### 10.2 Depósito al banco: elegir la cuenta

Hoy la cajera escribe el nombre del banco a mano. Se cambia por una **lista de las cuentas** con
banco y número (por ejemplo "BAC · 90123456 · Luis Fernando…"). Ventaja extra: la cajera ve el
número de cuenta para llenar la boleta.
- El dinero entra a esa cuenta **cuando se adjunta la boleta**, con el monto de la boleta.
- Mientras no hay boleta, aparece en la Tesorería como "en camino al banco".

### 10.3 Módulo nuevo: "Cuentas bancarias"

Administración → **Cuentas bancarias** (lo maneja el dueño). Por cada cuenta:

| Campo | Ejemplo |
|---|---|
| Banco | BAC, BI, Banrural |
| Número de cuenta | 90123456 |
| A nombre de | Luis Fernando… |
| Tipo | Monetaria / Ahorro |
| Para qué se usa | ☑ depósitos de las cajas ☑ transferencias de clientes ☑ pagos a proveedores |

- Las cajeras **ven banco y número** (para depositar) pero **nunca el saldo**: el saldo solo se ve en
  Tesorería.
- Las cuentas que ya creaste en Tesorería (BAC, BI, Banrural) pasan a ser estas mismas; el saldo de
  apertura se queda en Tesorería.

### 10.4 Terminales POS (dentro de Cuentas bancarias)

Por cada máquina POS:

| Campo | Ejemplo |
|---|---|
| Nombre | POS BAC Pacajá |
| Sucursal y caja donde está | Pacajá · Caja 1 |
| Deposita en | BAC · 90123456 |
| Comisión | 3.5 % (y si aplica, Q fijos por cobro) |
| Desde | 1 nov 2026 |

- **Editable**: si el BAC te cambia la comisión, pones la nueva **con su fecha**; lo cobrado antes
  se queda con la comisión de antes (no se reescribe el pasado).
- Con eso, **cada venta con tarjeta se reparte sola**:
  - **Banco** recibe lo vendido **menos la comisión**.
  - **La comisión es gasto de esa sucursal**: aparece en "Por sucursal". Hoy esa comisión no
    aparece en ningún lado y hace que las tiendas que cobran mucho con tarjeta se vean mejor de lo
    que están.
  - El **recargo de tarjeta** que ya le cobras al cliente sigue siendo venta, y se ve al lado de la
    comisión: así sabes si el recargo la cubre.
- Ya no hay que anotar "Comisión del banco" a mano para el POS (solo para otros cargos del banco).

### 10.5 Pagar en Compras: un solo selector

En la factura (registrarla pagada, "Saldar" o "Abonar") y en la compra rápida hecha **desde
Compras** (no desde la caja), se cambia "método de pago" por:

```
¿De dónde salió?   [Caja general]  [BAC 90123456]  [BI Zigi …]  [Banrural …]
```

- Caja general = efectivo. Cuenta de banco = transferencia o cheque (número de cheque opcional).
- Desde la caja chica de una sucursal **no se pregunta**: sale de esa gaveta, como hoy.
- Lo mismo en "Anotar gasto" desde la caja general (la luz, el contador).

### 10.6 Transferencias de clientes

Si hay **más de una cuenta** marcada "recibe transferencias" (BAC y BI Zigi), al cobrar con
transferencia la cajera toca a cuál le pagaron. Con una sola, no pregunta nada.

### 10.7 Orden (rápido)

| Paso | Qué | Para qué |
|---|---|---|
| 1 | Cuentas bancarias + terminales POS con comisión | Base de todo lo demás |
| 2 | Cierre tuyo → Caja general; depósito elige cuenta | Lo que pasa todos los días |
| 3 | Compras y gastos eligen de dónde salió | Las salidas grandes |
| 4 | Tarjeta (neto + comisión por sucursal) y transferencias por cuenta | Lo que entra al banco |

Al terminar el paso 4, la Tesorería ya no necesita casi nada a mano: solo tu sueldo, tus retiros,
traslados entre cuentas y el arqueo semanal.

---

## 11. Preguntas para arrancar

**A. ¿Cómo cierras tú la caja?** ¿Entras con tu usuario, o con tu PIN en la tablet de la
sucursal? (Si es con PIN, tu ficha de colaborador tiene que estar ligada a tu usuario; lo reviso
yo.) ¿Tu esposa también cierra?

> Respuesta:

**B. ¿Estás de acuerdo con 10.1?** Tus cierres y los de tu esposa van directo a la Caja general;
los de otra persona quedan "en camino".

> Respuesta:

**C. La comisión del POS BAC:** ¿es solo un porcentaje, o porcentaje + algo fijo por cobro? ¿Te
retienen además IVA u otro impuesto en el depósito? ¿Pagas una renta mensual por cada máquina?
(La renta iría como costo fijo de esa sucursal.) Si no lo sabes de memoria, un estado de cuenta del
BAC de octubre lo dice.

> Respuesta:

**D. ¿Cuántas máquinas POS hay y en qué sucursales?**

> Respuesta:

**E. Pendiente de antes:** ¿publico la regla de seguridad de la Tesorería, hago el commit e
instalamos?

> Respuesta:

---

## 12. Más automático: HECHO (1 nov 2026, sin probar en dispositivo)

Respuestas del dueño (sección 11): cierran con su usuario (OWNER, sin PIN); los cierres de otra
persona quedan "en camino"; la comisión es un %, con renta fija opcional (vacío = no cobran);
qué sucursales tienen POS es editable (SaaS, cada empresa pone las suyas).

### Lo automático se arma al leer, no se guarda
`domain/TreasuryLedger.kt::treasuryLedger` recibe cajas, depósitos, compras, abonos y gastos y
devuelve movimientos con id `auto_…` (no viven en Firestore, no se borran desde la tesorería: se
corrigen en su documento). Mismo principio que las cachés: corregir o borrar la fuente corrige el
saldo solo. Lo que no se sabe a qué cuenta va como "Por resolver" (`TreasuryGap`).

| Fuente | Entra / sale | Cuándo |
|---|---|---|
| Cierre de caja con retiro, cerrado por un OWNER (`closedByUserId`) | + Caja general | al cerrar |
| Cierre de otra persona | queda "En camino" → **Recibí** | — |
| Depósito con boleta (`BankDeposit.bankAccountId`) | + esa cuenta, monto de la boleta | boleta adjunta; sin boleta = "En camino al banco" |
| Tarjeta del turno (`totalCardSales`) | + cuenta de la terminal, − comisión del día | al cerrar (caja abierta: ya) |
| Transferencias del turno | + la cuenta que la cajera eligió (`Sale.transferAccountId`); lo que ningún cobro asigna → la única cuenta "recibe transferencias", o por resolver si hay 2+ | al cerrar |
| "Anotar ingreso → De caja general" (`FUND_ADDITION`, neto de correcciones) | − Caja general (`DRAWER_FUND`) | al anotarlo |
| "Entregar efectivo al dueño" a medio turno (`WITHDRAWAL` sin otro origen, ver `movesGeneralCash`) | dueño: + Caja general; otra persona: "En camino" → Recibí (id `retiro_{movimiento}`) | al anotarlo |
| Boleta del banco por turno (`posSettlement`) | − comisión (`POS_COMMISSION`), − IVA de la comisión 12 % (`POS_COMMISSION_VAT`, es costo: pequeño contribuyente no lo recupera), − retención % de ventas (`POS_TAX_RETENTION`, impuesto adelantado, no gasto) | al cerrar |
| Renta de terminal | − cuenta de la terminal, una vez al mes | inicio de mes |
| Compra pagada al registrarla (`Purchase.paidFromAccountId`) | − esa cuenta (paidAmount − abonos) | fecha de la compra |
| Abono (`PurchasePayment.accountId`) | − esa cuenta | fecha del abono; solo compras con `lastPaymentAt` ≥ apertura |
| Gasto a mano de caja general con cuenta (`Expense.paidFromAccountId`) | − esa cuenta | al anotarlo |

"Caja general" en compras y abonos se guarda como `TREASURY_CASH_GENERAL` (quien paga facturas no
puede leer `moneyAccounts`); el ledger lo traduce a la cuenta de efectivo.

### Módulo "Cuentas bancarias" (`presentation/treasury/BankAccounts*`)
- `bankAccounts/{id}`: banco, número, a nombre de, tipo, usos (depósitos / transferencias /
  proveedores). Sin saldo: lo leen todos (la cajera ve el número para la boleta). El saldo de inicio
  se pone en Tesorería ("Falta el saldo de inicio") y crea `moneyAccounts/{mismo id}`.
- `posTerminals/{id}`: sucursal, cajas (vacío = todas), cuenta donde deposita, tarifas con fecha
  (arreglos paralelos `rateFromDates/ratePercents/monthlyRents`). Cambiar la tarifa pregunta "desde
  hoy" (agrega) o "estaba mal escrita" (corrige la vigente).
- Reglas ya publicadas (todos leen, `MANAGE_TREASURY` escribe).

### Dónde se pregunta
- **Depositar al banco** (a medio turno y al cerrar): lista de cuentas con "depósitos de caja"; sin
  cuentas en el catálogo, se escribe el banco como antes.
- **Abonar / Saldar** factura: "¿De dónde salió?" (Caja general o banco → transferencia/cheque,
  referencia opcional) en vez de la forma de pago. Sin cuentas: forma de pago de siempre.
- **Cobro con transferencia** (sola o en pago dividido), con 2+ cuentas "recibe transferencias":
  chips "¿A qué cuenta le transfirieron?" en `PaymentDialog`; no deja cobrar sin elegir. Con una
  sola cuenta va sola. Viaja en `CheckoutPayment.transferAccountId` a la venta de pan y a las
  cuentas del restaurante; solo se guarda si esa venta lleva parte en transferencia.
  El ledger toma el TOTAL de la caja (`totalTransferSales`, que ya refleja anulaciones y
  correcciones) y lo reparte con los cobros COMPLETED de esa caja
  (`SaleRepository.getTransferSalesSince`: dos consultas por `paymentMethod` TRANSFER/MIXED, fecha
  en memoria); el resto (cobros viejos, corregidos a transferencia después, recibidos sin cobro)
  sigue la regla anterior.
- **Factura registrada "Pagado"** (no desde gaveta) y **compra rápida / Anotar gasto sin gaveta**:
  chips "¿De dónde salió?". Desde la caja de una sucursal no se pregunta.

### "Por sucursal"
`posFeeExpenses` convierte comisión (por turno, tarifa del día) y renta (tarifa del 1 del mes) en
gastos `STORE` de la sucursal de la terminal; `BranchResultViewModel` los suma a los gastos del mes,
así la regla de control de la empresa también los cuenta.

### Pendiente
- Corregir la forma de pago a transferencia no pregunta la cuenta (queda por resolver con 2+).

### Boleta del POS (2 nov)
Boleta real BAC: ventas Q544.50, comisión Q17.02 (3.125 %), "Crédito fiscal (IVA)" Q2.04 = 12 % de
la comisión, retención Q0.00, neto Q525.44. `PosTerminalRate` ganó `vatPercent` (las terminales
viejas leen 12) y `retentionPercent` (% sobre lo vendido; base a confirmar cuando aparezca una
boleta con retención). "Por sucursal" carga "Comisión POS (con IVA)". El formulario de la terminal
tiene "Probar con una boleta" que muestra el neto con las mismas cuentas.

### Costos fijos "Por pagar" (2 nov)
- `FixedBudgetItem.dueDay` (día de pago, opcional) y `Expense.paidAt`.
- `model/FixedPayable.kt::fixedPayables`: de los meses desde la apertura, los gastos `fijo_{item}_{mes}`
  sin pagar (`isPaidFixedExpense`: `paidAt`, cuenta o gaveta); del mes en curso además los costos
  fijos activos sin gasto. No hace falta "Anotar los del mes" antes: pagar lo anota.
- Tesorería → "Por pagar" (vencido en rojo según `dueDay`, el 31 cae al último día) → Pagar:
  monto del recibo (corrige el gasto del mes), cuenta, o "Ya estaba pagado" (sin cuenta = no mueve
  dinero). Escribe el MISMO gasto con id fijo (`payFixed`); el ledger lo descuenta en `paidAt`.
- Ojo: si en Costos fijos hay un renglón "Sueldo del dueño" y también se paga el sueldo desde
  Tesorería, se cuenta dos veces: quitar el renglón de Costos fijos.

### Planilla del mes (2 nov)
Decisiones del dueño: frecuencia por persona, IGSS por persona, pago mezclado (efectivo/transferencia),
la bonificación de Q250 ya va dentro del salario.
- Frecuencia = `Employee.paymentType` que ya existía ("Quincenal", "Mensual", "Semanal", "Jornal" →
  `PayFrequency`; Jornal = semanal; vacío = mensual). Nuevo `Employee.igssAffiliated` (parte privada PAY).
- `model/PayrollRun.kt`: pagos del mes = 1ª quincena (quincenales, ½ salario), 2ª quincena (quincenales
  ½ + mensuales completos) y semanas lunes–domingo que terminan en el mes (salario × 12/52).
  `payrollLines` propone salario, IGSS 4.83 % (patronal 12.67 % aparte) y descuenta lo que debe en su
  cuenta de crédito sin dejar el neto negativo. Efectivo o transferencia según tenga número de cuenta.
- `PayrollRunScreen` (ruta `payrollRun`, módulo "Planilla", `VIEW_EMPLOYEE_SALARY`): se corrige por fila
  (salario, horas extra, créditos, IGSS, método, incluir) y "Pagar": efectivo desde Caja general (o una
  cuenta), transferencias desde un banco. Guarda `PayrollRecord` PAID con id fijo
  `planilla_{run}_{empleado}` (el id lleva al empleado porque el descuento de crédito vive en la
  colección plana `creditMovements`) y `paidFromAccountId`; descuento de crédito por
  `syncPayrollCreditDeduction` (ahora compartido con la ficha).
- Ledger: `PAYROLL_PAYMENT` = −neto en la cuenta, en `paymentDate`. Las planillas sin cuenta (las de la
  ficha) no mueven dinero.
- `Employee.monthlyCost`: mientras trabaja, `max(pagado del mes, salario)` (a medio mes solo hay 1ª quincena).
- Fix 14 nov: `getPayrollRecord` devolvía un registro vacío para un doc inexistente (GitLive no
  falla al leer un doc que no está) → todos salían "Ya pagados" con `employeeId` vacío y la lista se
  cerraba por clave repetida `paid_`. Ahora `takeIf { it.exists }`; la clave usa `record.id`.
- **Vacaciones (14 nov)**: chip "Vacaciones" en Planilla. 15 días por **año de servicio** desde
  `hireDate` (`model/Vacation.kt`). Cada año se cierra con UNA planilla de id fijo `vacaciones_{n}`
  en la nómina del colaborador: pagada (no descansa; `vacationPay` = monto, IGSS si afiliado,
  `paidFromAccountId` → el ledger la resta) o gozada (monto 0, solo marca el año). Solo se mira el
  último año cumplido (los anteriores a la app no se persiguen). La fecha de ingreso se pone ahí
  mismo con calendario (`updateHireDate`, escritura parcial). **`hireDate` es medianoche UTC** (DatePicker y
  `formatEmployeeDate`): leerla con la zona local la corría un día; `hireLocalDate`/`hireDateMillis` usan UTC.
  `PayrollRunViewModel` es compartido (vive toda la sesión): `start()` relee Vacaciones si estaba abierta. `monthlyCost` suma `vacationPay + severancePay`
  ENCIMA de `max(pagado, salario)`: dentro del máximo, a medio mes no se veían. Ojo legal (art. 133):
  pagarlas sin descansar no las extingue; el dueño lo decidió así.
- **Aguinaldo y Bono 14 (16 nov)** — `model/Benefits.kt`. Genérico para cualquier panadería:
  - Empresa: `payrollSettings/main` (salario mínimo SIN bonificación, bonificación incentivo,
    aguinaldo/Bono 14 acordados por año completo; 0 = ley). Lo lee/escribe `EmployeeRepository`
    (`getPayrollSettings`), que lo pega a cada `Employee.payrollSettings` (transitorio, no se guarda)
    cuando lee la parte PAY: así `monthlyCost` aparta sin que cada reporte lea la config.
  - Ficha (private/pay): `receiptSalary` + `incentiveBonus` = cómo va en el recibo (el resto =
    horas extra; Sabropan da 2 recibos: salario mínimo + bonificación, y horas extra aparte);
    `receivesBenefits` (pacheras no; también saca de Vacaciones); `aguinaldoAgreed`/`bono14Agreed`
    por persona (0 = empresa).
  - Costo: **devengado**. `monthlyCost` suma (acordado aguinaldo + Bono 14)/12 y excluye los pagos
    `aguinaldo_{año}`/`bono14_{año}` (`isBenefitRecord`): pagar solo mueve dinero (ledger). Período
    aguinaldo 1 dic–30 nov (se paga dic), Bono 14 1 jul–30 jun (jul); proporcional por fecha de
    ingreso (sin fecha = completo). Base legal = `ordinarySalary` (recibo, si no el mínimo).
  - Planilla: chips Aguinaldo / Bono 14 con acordado vs ley y diferencia, monto editable, pago con
    id fijo por año. Regla publicada 16 nov: `payrollSettings` solo con `VIEW_EMPLOYEE_SALARY`.
  - Ficha: `ReceiptBreakdownSection` muestra cada valor con su origen ("de la empresa" / "propio" /
    "el resto"); los campos solo salen con "Esta persona tiene montos distintos" (verlos siempre hacía
    creer que había que llenarlos en cada ficha). Vacío = empresa: un cambio en la empresa alcanza a
    todos los que no son excepción.
  - **Pago por persona (16 nov)**: en planilla y en aguinaldo/Bono 14 cada tarjeta tiene su botón
    "Pagar a X" (diálogo con de dónde sale) → `pay`/`payBenefit(onlyEmployeeId)`. Nadie viene
    marcado (`included = false` al cargar); la casilla solo arma un pago en grupo ("Pagar los N
    marcados"). Arriba "Pagados X de Y · falta Q". En la vida real no se les paga a todos a la vez.
- Pendiente: pago del IGSS al instituto (laboral retenido + patronal) — hoy anotarlo como costo fijo o
  "Otro egreso"; aguinaldo y bono 14.

### Estado de resultados + punto de equilibrio (2 nov)
- `domain/IncomeStatement.kt::incomeStatement` con LOS MISMOS insumos que `branchResults`, y su
  `profit` = `BranchResultsMonth.companyCheck` (test `IncomeStatementTest`). Se calcula en
  `BranchResultViewModel` (estado `statement`, `pace`); pantalla `IncomeStatementScreen`, ruta
  `reports/income-statement`, primer reporte del grupo de costos (`VIEW_FINANCIAL_REPORT`).
- Renglones: ventas − materia prima − reventa = utilidad bruta; fijos (planilla y prestaciones,
  reparto, sueldo del dueño `sueldo_dueno_*`, `fijo_*` por categoría, renta POS) y variables
  (comisión POS `pos_comision_*` y el resto de gastos por categoría).
- Punto de equilibrio = fijos ÷ (1 − variables/ventas). Los fijos incluyen `fixedNotYetPosted`:
  costos fijos del presupuesto sin anotar y sueldo del dueño sin pagar (de `treasurySettings`;
  quien no es OWNER lee 0). No restan a la ganancia hasta que pasen.
- `BreakEvenPace` (solo mes en curso): necesario a hoy = PE × día/días del mes, arriba/abajo y
  cuánto vender por día el resto del mes.
- Limitación: inventario por compras del mes (sin conteo valorizado inicio/fin).


### Cargo del banco = gasto (nov 2026)
"Cargo del banco" decía "Es gasto" pero solo escribía el `TreasuryMovement`: bajaba el banco y
nada de la ganancia lo veía (estado de resultados y reportes leen `Expense`, no la tesorería).
Ahora `addSimpleMovement` con `BANK_FEE` escribe movimiento + `Expense` (SERVICIOS, `GENERAL`,
`paidFrom = GENERAL` **sin cuenta** para que el ledger no lo reste otra vez) con el mismo id
`cargo_banco_{ms}_{cuenta}`, por `TreasuryRepository.addMovementWithExpense` (antes
`payOwnerSalary`, mismo camino que el sueldo). `deleteMovement` borra el gasto de cualquier
movimiento con `expenseId`. Los cargos anotados antes de esto no tienen gasto: se borran y se
vuelven a anotar. "Otro egreso" sigue sin gasto a propósito; su texto ahora lo dice.

### Movimientos como estado de cuenta (nov 2026)
La lista plana no se entendía: un cobro con tarjeta eran 4 renglones (venta, comisión, IVA,
retención), todas las cuentas mezcladas y sin saldo. `domain/TreasuryStatement.kt::treasuryStatement`
(pura, `TreasuryStatementTest`) arma el estado de cuenta:
- **Un renglón por cobro con tarjeta** (turno + cuenta), con el neto; el desglose va en
  `CardChargeDialog`. El ledger ahora pone `sourceSessionId` en esos 4 automáticos para agruparlos.
- **Filtro por cuenta** (chips; null = todas las activas, saldo = dinero del negocio).
- **"Quedó"** por renglón: se calcula del saldo de hoy hacia atrás. Solo entra lo que cuenta
  (≥ apertura de su cuenta), así el último "Quedó" siempre es el saldo de la tarjeta de la cuenta.
- **Agrupado por día** con neto del día. Tabla (Hora/Movimiento/Cuenta/Entró/Salió/Quedó) con
  ≥ 600 dp; tarjetas en teléfono (`TreasuryStatementUi.kt`). Tope 150 renglones.

## Renglones con nombre y resumen del día (10 nov 2026)

- **Pago a proveedor**: el renglón dice "Pago a {proveedor}" (compra rápida: lo que trajo, `Purchase.listTitle()`); el detalle lleva sucursal · factura · referencia del abono (`paymentPayee`/`paymentDetail` en `TreasuryLedger.kt`). Se arma al leer, así que aplica también a lo viejo.
- **Retiro de caja recibido**: la sucursal va en un `BrandChip` sólido junto al título; la caja queda en el detalle. La sucursal sale de `sourceLabel` ("Sucursal · Caja", `splitWhere`).
- **Resumen del día** (botón en cada encabezado de día del estado de cuenta, `DaySummaryDialog`): `treasuryDaySummary` en `domain/TreasuryDaySummary.kt` junta, de TODAS las cuentas aunque haya filtro: retiros recibidos por sucursal con total y diferencia contra lo que dijo la caja; tarjeta por terminal POS (bruto = cifra del cierre de lote, comisión+IVA, retención, neto); transferencias; depósitos; pagos a proveedores. La tarjeta cuenta por fecha de cierre del turno (abiertos = hoy), igual que el ledger.

### Lista de movimientos por mes + búsqueda (11 nov 2026)

- La lista se ve **de mes en mes** (`treasuryStatement(month = StatementMonth)`), del mes de la primera apertura al actual. El "Quedó" se sigue calculando con todo lo anterior, así cuadra igual.
- **Lo que se lee de Firestore no cambió**: los saldos se derivan sumando todo desde la apertura, así que la lectura tiene que ser completa. Para leer solo un mes haría falta un saldo de cierre de mes guardado (pendiente si las lecturas crecen).
- Mes, búsqueda (sin tildes, por palabras: título, detalle, cuenta, monto) y filtro de cuenta van en un `stickyHeader` (`StatementToolbar`) que queda clavado arriba al bajar.
- Ingreso/egreso: flecha en círculo pálido (verde que entra / roja que sale) y monto de egreso en `Danger`. Chip de sucursal en `INFO` sólido (azul con letra blanca).
