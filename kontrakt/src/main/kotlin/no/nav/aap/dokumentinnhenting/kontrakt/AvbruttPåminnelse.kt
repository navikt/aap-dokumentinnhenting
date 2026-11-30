package no.nav.aap.dokumentinnhenting.kontrakt

import java.time.LocalDateTime
import java.util.UUID

public data class AvbruttPåminnelse(
    val avbruttAv: String,
    val avbruttTidspunkt: LocalDateTime,
    val navnBehandler: String,
    val tidspunktOpprinneligForespørsel: LocalDateTime,
    val bestillingId: UUID,
    val behandlingsReferanse: UUID
)