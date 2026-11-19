package com.bakery.erp.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn

/**
 * Corre fuera del hilo de la pantalla todo lo que va ANTES en el flujo: convertir los
 * documentos de Firestore a modelos (y ordenarlos/filtrarlos) en cada snapshot. En el hilo
 * principal, un listener que trae cientos de documentos congelaba la caja justo cuando la
 * cajera tocaba un producto o esperaba el vuelto. Lo que va DESPUÉS (`collect`) sigue en el
 * hilo del ViewModel, así que el estado se publica igual que antes.
 */
fun <T> Flow<T>.offMain(): Flow<T> = flowOn(Dispatchers.Default)
