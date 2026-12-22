package com.bakery.erp.model

/**
 * "Retiro de administración": un administrador se lleva efectivo de una caja abierta. Antes de
 * anotar el monto demuestra que es él con un código que le llega a SU teléfono
 * (functions/access/cashPickup.js; el porqué, en arquitectura/pos-ventas.md).
 */

/** Largo del código, igual que en el servidor. */
const val CASH_PICKUP_CODE_LENGTH = 6

/** Código vigente que le mandaron a esta cuenta. Solo lo puede leer su dueño (firestore.rules). */
data class CashPickupCode(
    /** Solicitud que lo generó: cada código nuevo trae otra. */
    val requestId: String,
    val code: String,
    /** "Democracia · Caja 1". */
    val place: String,
    val expiresAt: Long
)

/**
 * A quién se le puede entregar el efectivo: administradores con cuenta propia (correo y
 * contraseña). Ni colaboradores ni la cuenta de un equipo. El servidor lo vuelve a validar.
 */
fun cashPickupAdmins(users: List<User>): List<User> = users
    .filter { it.role == UserRole.OWNER || it.role == UserRole.ADMIN }
    .filter { it.canEnter && !it.isDeviceAccount }
    .sortedBy { it.pickupName.lowercase() }

val User.pickupName: String get() = displayName.ifBlank { email }

/** Está en la caja con su propia cuenta: ya entró con su contraseña, no hace falta código. */
fun needsPickupCode(admin: User, currentUser: User): Boolean = admin.id != currentUser.id

/** ¿Esta cuenta puede recibir códigos? Decide si vale la pena escucharlos. */
fun receivesPickupCodes(account: User): Boolean = cashPickupAdmins(listOf(account)).isNotEmpty()
