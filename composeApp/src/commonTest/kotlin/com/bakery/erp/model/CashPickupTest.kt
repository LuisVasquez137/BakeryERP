package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CashPickupTest {
    private fun user(id: String, name: String, role: UserRole = UserRole.OWNER) = User(
        id = id, orgId = "c", email = "$id@x.com", displayName = name, role = role,
        branchIds = emptyList(), isActive = true
    )

    @Test
    fun solo_administradores_activos_con_cuenta_propia() {
        val list = cashPickupAdmins(listOf(
            user("s", "sindel"),
            user("f", "Fernando"),
            user("a", "Ana", UserRole.ADMIN),
            user("e", "Encargada", UserRole.EMPLOYEE),
            user("t", "Tablet").copy(isDeviceAccount = true),
            user("x", "Ex").copy(isActive = false),
            user("p", "Pendiente").copy(isApproved = false)
        ))
        assertEquals(listOf("a", "f", "s"), list.map { it.id })
    }

    @Test
    fun el_codigo_solo_sobra_si_quien_se_lo_lleva_es_quien_esta_en_la_caja() {
        val fernando = user("f", "Fernando")
        assertFalse(needsPickupCode(fernando, fernando))
        assertTrue(needsPickupCode(user("s", "Sindel"), fernando))
        assertTrue(needsPickupCode(fernando, user("t", "Cajera", UserRole.EMPLOYEE)))
    }

    @Test
    fun sin_nombre_se_muestra_el_correo() {
        assertEquals("f@x.com", user("f", " ").pickupName)
    }
}
