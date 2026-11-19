// Pruebas de la parte pura de la facturación: `node --test fel/`
const test = require("node:test");
const assert = require("node:assert/strict");
const {
  buildFacturaNuc, buildItems, prorateDiscount, absorberRecargo, referenciaInterna, numeroALetras, idReceptorParaXml,
  lineasFacturables,
} = require("./nucXmlBuilder");

const emisor = {
  nit: "593221-6",
  nombreEmisor: "EMPRESA DE PRUEBA",
  nombreComercial: "Panadería Bombero",
  direccion: "Zona 1",
  codigoEstablecimiento: "1",
  afiliacionIVA: "GEN",
  regimenISR: "OPCIONAL",
};

const valor = (xml, tag) => [...xml.matchAll(new RegExp(`<${tag}>([^<]*)</${tag}>`, "g"))].map((m) => Number(m[1]));

test("cada item cumple Total = Qty × Price − Descuento, e IVA = Total − Total/1.12", () => {
  const { items, granTotal, totalIVA } = buildItems([
    { description: "Pan de Q0.50", qty: 30, unitPrice: 0.5 },
    { description: "Galletas", qty: 2, unitPrice: 12.5, discount: 2.5 },
  ]);
  assert.equal(items.length, 2);
  assert.equal(granTotal, 15 + 22.5);
  const iva1 = 15 - Math.round(15 / 1.12 * 100) / 100;
  const iva2 = 22.5 - Math.round(22.5 / 1.12 * 100) / 100;
  assert.equal(totalIVA, Math.round((iva1 + iva2) * 100) / 100);
  assert.match(items[1], /<Discount>\s*<Amount>2\.500000<\/Amount>/);
});

test("los totales del documento son la suma exacta de los items", () => {
  const { xml, granTotal, totalIVA, docType } = buildFacturaNuc({
    emisor,
    receptor: { id: "CF", nombre: "CONSUMIDOR FINAL" },
    lines: [
      { description: "Pastel", qty: 1, unitPrice: 85 },
      { description: "Café", qty: 3, unitPrice: 7.25, discount: 1.1 },
    ],
    referenciaInterna: "BKOS-TEST-1",
  });
  assert.equal(docType, "FACT");
  const totalItems = valor(xml, "TotalItem").reduce((a, b) => a + b, 0);
  assert.equal(Math.round(totalItems * 100) / 100, granTotal);
  const ivaItems = [...xml.matchAll(/<Tax>[\s\S]*?<Amount>([^<]*)<\/Amount>/g)].map((m) => Number(m[1]));
  assert.equal(Math.round(ivaItems.reduce((a, b) => a + b, 0) * 100) / 100, totalIVA);
  assert.match(xml, /<InvoiceTotal>105\.650000<\/InvoiceTotal>/);
  assert.match(xml, /<TaxID>5932216<\/TaxID>/, "el NIT va sin guion ni ceros");
  assert.match(xml, /VALIDAR_REFERENCIA_INTERNA" Value="VALIDAR"/);
});

test("pequeño contribuyente: FPEQ, sin impuestos y una sola frase", () => {
  const { xml, docType } = buildFacturaNuc({
    emisor: { ...emisor, afiliacionIVA: "PEQ" },
    receptor: { id: "CF" },
    lines: [{ description: "Pan", qty: 10, unitPrice: 1 }],
    referenciaInterna: "BKOS-TEST-2",
  });
  assert.equal(docType, "FPEQ");
  assert.doesNotMatch(xml, /<Taxes>/);
  assert.equal((xml.match(/TipoFrase/g) || []).length, 1);
});

test("sin detalle: una sola línea por el mismo total", () => {
  const { xml, granTotal } = buildFacturaNuc({
    emisor,
    receptor: { id: "CF" },
    lines: [{ description: "A", qty: 3, unitPrice: 4.33 }, { description: "B", qty: 1, unitPrice: 10 }],
    referenciaInterna: "BKOS-TEST-3",
    descripcionUnica: "Venta de productos",
  });
  assert.equal((xml.match(/<Item /g) || []).length, 1);
  assert.equal(granTotal, 22.99);
});

test("las líneas en cero no entran (la SAT no acepta items sin monto)", () => {
  const { items } = buildItems([
    { description: "Regalo", qty: 1, unitPrice: 5, discount: 5 },
    { description: "Pan", qty: 2, unitPrice: 1 },
  ]);
  assert.equal(items.length, 1);
});

test("el descuento global se reparte al centavo entre las líneas", () => {
  const lines = prorateDiscount([
    { qty: 1, unitPrice: 10 }, { qty: 1, unitPrice: 10 }, { qty: 1, unitPrice: 10 },
  ], 1);
  const total = lines.reduce((a, l) => a + l.discount, 0);
  assert.equal(Math.round(total * 100), 100);
  assert.deepEqual(lines.map((l) => l.discount).sort(), [0.33, 0.33, 0.34]);
});

test("la referencia interna es estable ante el orden de las ventas y distinta por cobro", () => {
  assert.equal(referenciaInterna("c1", ["b", "a"]), referenciaInterna("c1", ["a", "b"]));
  assert.notEqual(referenciaInterna("c1", ["a"]), referenciaInterna("c1", ["a", "b"]));
  assert.ok(referenciaInterna("c1", ["a"]).startsWith("BKOS-"));
  // Volver a facturar tras anular cambia la referencia; la versión 0 es la de siempre.
  assert.equal(referenciaInterna("c1", ["a"], 0), referenciaInterna("c1", ["a"]));
  assert.notEqual(referenciaInterna("c1", ["a"], 1), referenciaInterna("c1", ["a"]));
  assert.notEqual(referenciaInterna("c1", ["a"], 2), referenciaInterna("c1", ["a"], 1));
});

test("receptor y montos en letras", () => {
  assert.equal(idReceptorParaXml("1234567-K"), "1234567K");
  assert.equal(idReceptorParaXml(""), "CF");
  assert.equal(numeroALetras(197.5), "CIENTO NOVENTA Y SIETE QUETZALES CON 50/100");
  assert.equal(numeroALetras(0.5), "CERO QUETZALES CON 50/100");
});

// ── Recargo por tarjeta repartido (debe coincidir con CardPaymentRulesTest de la app) ──
const totalDe = (ls) => Math.round(ls.reduce((a, l) => a + l.qty * Math.round(l.unitPrice * 100), 0));

test("el recargo se reparte en centavos por unidad y la factura suma lo cobrado", () => {
  const ls = absorberRecargo([
    { description: "Champurrada", qty: 10, unitPrice: 1 },
    { description: "Pastel", qty: 1, unitPrice: 20 },
  ], 1.5);
  assert.equal(totalDe(ls), 3150);
  assert.deepEqual(ls.map((l) => [l.description, l.qty, l.unitPrice]), [
    ["Champurrada", 10, 1.05], ["Pastel", 1, 21],
  ]);
  assert.ok(!ls.some((l) => /recargo/i.test(l.description)));
});

test("sin renglón de una unidad se separa una unidad del más grande", () => {
  const ls = absorberRecargo([{ description: "Pan", qty: 3, unitPrice: 1 }], 0.1);
  assert.equal(totalDe(ls), 310);
  assert.deepEqual(ls.map((l) => [l.qty, l.unitPrice]), [[2, 1.03], [1, 1.04]]);
});

test("sin cantidades enteras queda como cargo adicional", () => {
  const ls = absorberRecargo([{ description: "Pan por libra", qty: 1.5, unitPrice: 8 }], 0.6);
  assert.equal(ls.length, 2);
  assert.equal(ls[1].description, "Cargo adicional");
});

test("oferta: la factura muestra el precio normal con su descuento y suma lo cobrado", () => {
  const ventaLineas = [
    { productName: "Porción", quantity: 3, unitPrice: 12, subtotal: 36, promotionId: "o1", listUnitPrice: 18 },
    { productName: "Porción", quantity: 1, unitPrice: 18, subtotal: 18 },
  ];
  const ls = lineasFacturables(ventaLineas, { discount: 0 });
  assert.equal(ls[0].unitPrice, 18);
  assert.equal(ls[0].discount, 18);
  assert.equal(ls[1].discount, 0);
  const { granTotal } = buildItems(ls);
  assert.equal(granTotal, 54);
});

test("oferta + descuento de colaborador: los dos se respetan", () => {
  const ventaLineas = [{ productName: "Porción", quantity: 2, unitPrice: 12, subtotal: 24, promotionId: "o1", listUnitPrice: 18 }];
  const ls = lineasFacturables(ventaLineas, { discount: 2.4 });
  const { granTotal } = buildItems(ls);
  assert.equal(granTotal, 21.6);
});

test("cuenta de ComandaYa con detalle incompleto: la factura completa el total cobrado", () => {
  // Orden 21 de Democracia (12 nov 2026): llegó solo la primera ronda.
  const ventaLineas = [
    { productName: "Pollo rostizado", quantity: 1, unitPrice: 30, subtotal: 30 },
    { productName: "Sabro churrasco", quantity: 1, unitPrice: 40, subtotal: 40 },
    { productName: "Fresco", quantity: 1, unitPrice: 9, subtotal: 9 },
    { productName: "Caldo de res", quantity: 1, unitPrice: 39.5, subtotal: 39.5 },
  ];
  const ls = lineasFacturables(ventaLineas, { source: "COMANDAYA", total: 195.5, discount: 0 });
  assert.equal(ls.length, 5);
  assert.equal(ls[4].description, "Consumo restaurante");
  assert.equal(ls[4].unitPrice, 77);
  assert.equal(buildItems(ls).granTotal, 195.5);
});

test("cuenta de ComandaYa que cuadra (con descuento y domicilio) no lleva renglón extra", () => {
  const ventaLineas = [{ productName: "Sabro Delux", quantity: 1, unitPrice: 38, subtotal: 38 }];
  const ls = lineasFacturables(ventaLineas, { source: "COMANDAYA", total: 40.4, discount: 7.6, externalDeliveryFee: 10 });
  assert.ok(!ls.some((l) => l.description === "Consumo restaurante"));
  assert.equal(buildItems(ls).granTotal, 40.4);
});

test("venta del POS: las líneas mandan, no se completa contra el total", () => {
  const ls = lineasFacturables([{ productName: "Pan", quantity: 2, unitPrice: 1, subtotal: 2 }], { total: 5, discount: 0 });
  assert.equal(ls.length, 1);
});

test("oferta + recargo de tarjeta: no se duplica el descuento al partir la línea", () => {
  const ventaLineas = [
    { productName: "Pan de muerto", quantity: 3, unitPrice: 3, subtotal: 9, promotionId: "o1", listUnitPrice: 5 },
    { productName: "Recargo", quantity: 1, unitPrice: 0.5, subtotal: 0.5, cardSurcharge: true },
  ];
  const ls = lineasFacturables(ventaLineas, { discount: 0 });
  const { granTotal } = buildItems(ls);
  assert.equal(granTotal, 9.5);
  assert.ok(!ls.some((l) => /recargo/i.test(l.description)));
});
