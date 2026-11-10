# Restaurante: huevo y "Pan en platillos" — 10 nov 2026

Revisión con datos reales (cuentas de ComandaYa de los últimos 10 días). **No se cambió nada.**

---

## 1. ¿"Pan en platillos" a veces no descuenta?

**Sí descuenta. Lo que pasa es que el pan se asignó después de que se vendió el platillo.**

De las 181 cuentas que llevaban pan en los últimos 10 días:

| | Cuentas |
|---|---|
| Descontaron bien | **169** |
| No descontaron todo | **12** |

Las 12 tienen la misma causa: el platillo **todavía no tenía su pan asignado el día que se vendió**.
El pan se le puso uno o varios días después, y el sistema solo pone al día las cuentas
**del mismo día** en que se asigna.

| Platillo | Se vendió sin pan | Se le asignó el pan |
|---|---|---|
| Shecas con queso, Conchas, Pan integral pequeño | 2 nov | 3 nov |
| Cheesecake de Melocotón | 2 nov | 3 nov |
| Sandwich jamón pavo | 3 nov | 4 nov |
| Lasaña de pollo | 31 oct | 2 nov |
| Pan de Yemas Pequeño | 5 nov | 9 nov |
| Combo pache dulce (plátano y pollo) | 7 nov | 9 nov |
| Copa de yogurt | 2 y 7 nov | 9 nov |
| Pastel de tres leches Grande | 7 nov | 9 nov |

**¿Por qué no se corrigen los días anteriores al asignar el pan?** A propósito: el conteo de
pan de esa noche ya cerró y ese pan ya se anotó como **faltante**. Si ahora también se
descontara como platillo, saldría dos veces. Desde que se asigna, todo sale bien.

### Dos cosas raras en la lista actual

- **"Pan de Yemas Pequeño" está asignado a "Pan de yemas GRANDE".** Seguramente se escogió
  mal; hay que cambiarlo al pequeño.
- **"Pan pequeño" (56 vendidos en 10 días entre Democracia y Bombero) no tiene pan asignado.**
  Si es pan del mostrador, cada uno sale como faltante en el conteo.

### El problema de fondo: estar vigilando la lista

Un platillo solo aparece en la lista cuando se vende por primera vez. Hoy hay **152 platillos,
53 con pan**, y no hay manera de distinguir "ya lo revisé, no lleva pan" (caldo, gaseosa) de
"todavía no lo he revisado". Por eso se escapan.

**Propuesta (P1):**
- Cada platillo nuevo entra como **"Por revisar"** y la pantalla los muestra arriba, con un
  contador en Inicio.
- Botón **"No lleva pan"** para sacarlo de la lista sin asignarle nada.
- **Aviso al dueño/encargada** cuando llega un platillo nuevo, para asignarlo **el mismo
  día**. Ese mismo día el sistema todavía corrige solo las cuentas.

---

## 2. ¿Cómo descontar el huevo del restaurante? (ej. Democracia)

El huevo de la cocina sale del **mismo insumo Huevos de la sucursal** que vende la tienda. Si
nadie lo registra, en el próximo conteo físico de huevo aparece como faltante.

### Opción A — Ponerlo en "Pan en platillos" (huevos por platillo)

Ejemplo: Omelette 2 huevos, Desayuno Sabropan 2, Huevos unidad 1…

- ✅ Exacto por cuenta, la cocina no anota nada.
- ❌ El huevo va en muchos platillos y en cantidades que cambian (empanizados, cordon bleu,
  panqueques, waffles, chilaquiles, menú infantil…). Hay que asignar y mantener muchos más
  platillos que con el pan, y es exactamente la lista que hoy cuesta vigilar.
- ❌ El huevo quebrado o el que se usa para empanizar nunca queda en un platillo.
- Hoy además **no se puede**: la pantalla solo deja escoger pan, no insumos. Habría que
  programarlo (en la app y en el servidor).

### Opción B — "Salida a cocina" por cartón (recomendada)

Cuando la cocina toma huevos del mostrador, la encargada lo anota en la caja:
**Sacar del mostrador → "Para la cocina" → 1 cartón** (o media caja, o sueltos).

- ✅ Un registro por cartón, no por platillo. Cubre todo: platillos, empanizados, quebrados.
- ✅ No hay lista que mantener; un platillo nuevo no se escapa.
- ✅ Usa la pantalla que la encargada ya conoce, que ya funciona con huevo (descuenta del
  insumo Huevos con su Kardex).
- ✅ El tiempo entre un cartón y el siguiente dice cuánto huevo gasta la cocina por día.
- ❌ El inventario baja de golpe al sacar el cartón, no huevo por huevo. Entre un cartón y otro
  el sistema dice menos de lo que hay en la cocina. Es la misma decisión que se tomó con la
  harina en planta ("Anotar material").
- Falta programar: agregar el tipo "Para la cocina" (sin PIN y sin cuota, como el pan de
  colaborador). El costo va a consumo del restaurante.

**Mi recomendación: B para el huevo, y dejar "Pan en platillos" solo para el pan.** El pan sí
tiene sentido por platillo porque es 1 pieza fija (1 pirujo por sandwich). El huevo es un
ingrediente de cocina y se controla mejor por cartón, igual que la planta controla la harina
por saco.

---

## 3. Para decidir

- [ ] **P1.** Platillos "Por revisar" + botón "No lleva pan" + aviso de platillo nuevo.
- [ ] **P2.** Huevo del restaurante con **Opción B** ("Para la cocina" en Sacar del mostrador).
- [ ] **P2-alt.** Huevo con **Opción A** (insumos por platillo en "Pan en platillos").
- [ ] **P3.** Corregir "Pan de Yemas Pequeño" → pan de yemas pequeño (lo puedes hacer tú en la
      pantalla, o lo hago yo).
- [ ] **P4.** Revisar "Pan pequeño": ¿qué pan es? Para asignárselo.
