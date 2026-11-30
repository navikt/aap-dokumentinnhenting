package dokumentinnhenting.repositories

import dokumentinnhenting.integrasjoner.syfo.bestilling.DialogmeldingRecord
import dokumentinnhenting.integrasjoner.syfo.bestilling.DokumentasjonType
import dokumentinnhenting.integrasjoner.syfo.bestilling.PåminnelseHistorikkRecord
import dokumentinnhenting.integrasjoner.syfo.bestilling.PåminnelseRecord
import dokumentinnhenting.integrasjoner.syfo.bestilling.PåminnelseStatus
import dokumentinnhenting.randomNavIdent
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.dbtest.TestDataSource
import no.nav.aap.komponenter.verdityper.Bruker
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.UUID.randomUUID

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PåminnelseHistorikkRepositoryImplTest {

    private lateinit var dataSource: TestDataSource

    @BeforeAll
    fun setup() {
        dataSource = TestDataSource()
    }

    @AfterAll
    fun teardown() {
        dataSource.close()
    }

    @Test
    fun `lagreNyPåminnelseTilstand lagrer tilstand`() {
        val opprettetAv = Bruker("Behandler NAV")
        val endringTidspunkt = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS)

        val dialogmelding = lagDialogmeldingRecord()
        val returnertDialogmeldingId = dataSource.transaction { connection ->
            val dialogmeldingRepository = DialogmeldingRepositoryImpl(connection)

            dialogmeldingRepository.opprettDialogmelding(dialogmelding)
        }

        val påminnelse = lagPåminnelseRecord(returnertDialogmeldingId)
        val lagretPåminnelse = dataSource.transaction { connection ->
            val repository = PåminnelseRepositoryImpl(connection)

            repository.opprettPåminnelseEllerOppdaterStatus(påminnelse)
            repository.hentPåminnelseForDialogmeldingId(returnertDialogmeldingId).first()
        }

        dataSource.transaction { connection ->
            val repository = PåminnelseHistorikkRepositoryImpl(connection)

            repository.lagreNyPåminnelseStatusEndring(lagretPåminnelse, opprettetAv, endringTidspunkt)
        }

        val lagretPåminnelseRecord = dataSource.transaction { connection ->
            val repository = PåminnelseHistorikkRepositoryImpl(connection)

            repository.hentPåminnelserPåPåminnelseId(lagretPåminnelse.id!!).firstOrNull()
        }

        assertThat(lagretPåminnelseRecord).isNotNull
        assertThat(lagretPåminnelseRecord?.påminnelseId).isEqualTo(lagretPåminnelse.id)
        assertThat(lagretPåminnelseRecord?.opprettetAv).isEqualTo(opprettetAv)
        assertThat(lagretPåminnelseRecord?.påminnelseStatus).isEqualTo(påminnelse.status)
        assertThat(lagretPåminnelseRecord?.hendelseTidspunkt).isEqualTo(endringTidspunkt)
    }

    @Test
    fun `hentHistorikkForPåminnelserSisteHendelseFørst henter siste historikk for hver ID`() {
        val påminnelseTreff1ØnsketOpprettetAv = Bruker("a12345")
        val påminnelseTreff1IkkeØnsketOpprettetAv = Bruker("a56789")
        val påminnelseTreff2ØnsketOpprettetAv = Bruker("b13579")
        val påminnelseTreff2IkkeØnsketOpprettetAv = Bruker("b24680")
        val baseTid = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS)
        val sisteForespørselSendtTidspunkt = baseTid

        val dialogmeldingTreff1 = lagDialogmeldingRecord()
        val dialogmeldingTreff2 = lagDialogmeldingRecord()
        val dialogmeldingIkkeRelevant = lagDialogmeldingRecord()

        val returnerteDialogmeldingIDer = dataSource.transaction { connection ->
            val dialogmeldingRepository = DialogmeldingRepositoryImpl(connection)

            val dialogmeldingIdListe = listOf(
                dialogmeldingRepository.opprettDialogmelding(dialogmeldingTreff1),
                dialogmeldingRepository.opprettDialogmelding(dialogmeldingTreff2),
                dialogmeldingRepository.opprettDialogmelding(dialogmeldingIkkeRelevant)
            )
            dialogmeldingIdListe
        }

        val lagredePåminnelser = dataSource.transaction { connection ->
            val repository = PåminnelseRepositoryImpl(connection)

            val påminnelseIdListe = mutableListOf<Long>()
            påminnelseIdListe.add(repository.opprettPåminnelseEllerOppdaterStatus(
                lagPåminnelseRecord(returnerteDialogmeldingIDer[0])
            ))
            påminnelseIdListe.add(repository.opprettPåminnelseEllerOppdaterStatus(
                lagPåminnelseRecord(returnerteDialogmeldingIDer[1])
            ))
            påminnelseIdListe.add(repository.opprettPåminnelseEllerOppdaterStatus(
                lagPåminnelseRecord(returnerteDialogmeldingIDer[2])
            ))
            repository.hentPåminnelseForDialogmeldinger(returnerteDialogmeldingIDer)
        }

        dataSource.transaction { connection ->
            val repository = PåminnelseHistorikkRepositoryImpl(connection)

            // Påminnelse 1 - Treff
            val påminnelseTreff1 = lagredePåminnelser[0]
            repository.lagreNyPåminnelseStatusEndring(
                påminnelseTreff1.copy(status = PåminnelseStatus.PLANLAGT),
                påminnelseTreff1IkkeØnsketOpprettetAv,
                baseTid.minusDays(9)
            )
            repository.lagreNyPåminnelseStatusEndring(
                påminnelseTreff1.copy(status = PåminnelseStatus.AVBRUTT),
                påminnelseTreff1ØnsketOpprettetAv,
                baseTid.minusDays(7)
            )

            // Påminnelse 2 - Treff
            val påminnelseTreff2 = lagredePåminnelser[1]
            repository.lagreNyPåminnelseStatusEndring(
                påminnelseTreff2.copy(status = PåminnelseStatus.PLANLAGT),
                påminnelseTreff2IkkeØnsketOpprettetAv,
                baseTid.minusDays(8)
            )
            repository.lagreNyPåminnelseStatusEndring(
                påminnelseTreff2.copy(status = PåminnelseStatus.AVBRUTT),
                påminnelseTreff2IkkeØnsketOpprettetAv,
                baseTid.minusDays(6)
            )
            repository.lagreNyPåminnelseStatusEndring(
                påminnelseTreff2.copy(status = PåminnelseStatus.SENDT, sisteForespørselSendt = sisteForespørselSendtTidspunkt),
                påminnelseTreff2ØnsketOpprettetAv,
                baseTid.minusDays(4)
            )

            // Påminnelse 3 - Ikke treff
            val påminnelseIkkeRelevant = lagredePåminnelser[2]
            repository.lagreNyPåminnelseStatusEndring(
                påminnelseIkkeRelevant.copy(status = PåminnelseStatus.PLANLAGT),
                påminnelseTreff1IkkeØnsketOpprettetAv,
                baseTid.minusDays(3)
            )
        }

        val historikk = dataSource.transaction { connection ->
            val repository = PåminnelseHistorikkRepositoryImpl(connection)
            val påminnelseIDerSomSkalHentes = lagredePåminnelser.filter {
                it.dialogmeldingId == returnerteDialogmeldingIDer[0] ||
                it.dialogmeldingId == returnerteDialogmeldingIDer[1]
            }.map { it.id!! }

            repository.hentHistorikkForPåminnelserSisteHendelseFørst(påminnelseIDerSomSkalHentes)
        }

        assertThat(historikk).hasSize(2)
        assertThat(historikk[0]).isEqualTo(
            PåminnelseHistorikkRecord(
                id = historikk[0].id,
                påminnelseId = lagredePåminnelser[0].id!!,
                opprettetAv = påminnelseTreff1ØnsketOpprettetAv,
                påminnelseStatus = PåminnelseStatus.AVBRUTT,
                sisteForespørselSendt = null,
                hendelseTidspunkt = historikk[0].hendelseTidspunkt,
            )
        )
        assertThat(historikk[1]).isEqualTo(
            PåminnelseHistorikkRecord(
                id = historikk[1].id,
                påminnelseId = lagredePåminnelser[1].id!!,
                opprettetAv = påminnelseTreff2ØnsketOpprettetAv,
                påminnelseStatus = PåminnelseStatus.SENDT,
                sisteForespørselSendt = sisteForespørselSendtTidspunkt,
                hendelseTidspunkt = historikk[1].hendelseTidspunkt,
            )
        )
    }

    private fun lagDialogmeldingRecord(
        uuid: UUID = randomUUID(),
        behandlingsreferanse: UUID = randomUUID(),
        saksnummer: String = "SAK-001",
        tidligereBestillingReferanse: UUID? = null,
        personIdent: String = randomNavIdent(),
        samtaleRef: UUID = randomUUID(),
        dokumentasjonType: DokumentasjonType = DokumentasjonType.L8
    ) = DialogmeldingRecord(
        bestillerNavIdent = randomNavIdent(),
        dialogmeldingUuid = uuid,
        behandlingsReferanse = behandlingsreferanse,
        behandlerRef = "behandlerRef-123",
        behandlerHprNr = "12344321",
        personIdent = personIdent,
        personNavn = "Ola Nordmann",
        saksnummer = saksnummer,
        dokumentasjonType = dokumentasjonType,
        behandlerNavn = "Dr. Behandler",
        fritekst = "En fritekst",
        tidligereBestillingReferanse = tidligereBestillingReferanse,
        samtaleRef = samtaleRef,
    )

    private fun lagPåminnelseRecord(
        dialogmeldingId: UUID,
        id: Long? = null,
        behandlingsreferanse: UUID = randomUUID(),
        status: PåminnelseStatus = PåminnelseStatus.PLANLAGT,
        påminnelseDato: LocalDate = LocalDate.now().plusDays(22),
        opprettetTidspunkt: LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS),
        sisteForespørselSendt: LocalDateTime? = null,
    ) = PåminnelseRecord(
        id = id,
        dialogmeldingId = dialogmeldingId,
        behandlingsReferanse = behandlingsreferanse,
        status = status,
        påminnelseDato = påminnelseDato,
        opprettetTidspunkt = opprettetTidspunkt,
        sisteForespørselSendt = sisteForespørselSendt
    )
}