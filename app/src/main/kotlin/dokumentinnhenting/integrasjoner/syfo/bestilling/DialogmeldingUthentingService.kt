package dokumentinnhenting.integrasjoner.syfo.bestilling

import dokumentinnhenting.api.tilFellesDialogmeldingDto
import dokumentinnhenting.api.tilPåminnelseRecord
import dokumentinnhenting.repositories.DialogmeldingRepositoryImpl
import dokumentinnhenting.repositories.MottattDialogmeldingRepository
import dokumentinnhenting.repositories.PåminnelseHistorikkRepository
import dokumentinnhenting.repositories.PåminnelseRepository
import dokumentinnhenting.unleash.FeatureToggles
import dokumentinnhenting.unleash.UnleashGateway
import no.nav.aap.behandlingsflyt.kontrakt.behandling.BehandlingReferanse
import no.nav.aap.dokumentinnhenting.kontrakt.AvbruttPåminnelse
import no.nav.aap.dokumentinnhenting.kontrakt.FellesDialogmeldingDto
import java.time.LocalDateTime
import java.util.UUID

class DialogmeldingUthentingService(
    val dialogmeldingRepository: DialogmeldingRepositoryImpl,
    val mottattDialogmeldingRepository: MottattDialogmeldingRepository,
    val påminnelseRepository: PåminnelseRepository,
    val påminnelseHistorikkRepository: PåminnelseHistorikkRepository,
    val unleash: UnleashGateway
) {
    fun hentFellesDialogmeldingerForSak(saksnummer: String): List<FellesDialogmeldingDto> {
        val sendteDialogmeldinger = hentSendteDialogmeldinger(saksnummer)
        val mottatteDialogmeldinger = hentMottatteDialogmeldinger(saksnummer)

        return sendteDialogmeldinger + mottatteDialogmeldinger
    }

    private fun hentSendteDialogmeldinger(saksnummer: String): List<FellesDialogmeldingDto> {
        val sendteDialogmeldinger = dialogmeldingRepository.hentForSaksnummer(saksnummer)

        val dialogmeldingIDerSomKanPåminnes = if (unleash.isEnabled(FeatureToggles.KnappForManuellPaaminnelse)) {
            leggTilManglendePåminnelser(
                sendteDialogmeldinger.filter { it.dokumentasjonType == DokumentasjonType.L40 }
            )

            val dialogmeldingIDerSomKanPåminnes = utledKanSendeManuellPåminnelseMedDato(
                sendteDialogmeldinger.filter { it.dokumentasjonType == DokumentasjonType.L40 }
            )

            return sendteDialogmeldinger.map {
                it.tilFellesDialogmeldingDto(dialogmeldingIDerSomKanPåminnes)
            }
        } else {
            emptyMap<UUID, LocalDateTime?>()
        }

        return sendteDialogmeldinger.map {
            it.tilFellesDialogmeldingDto(dialogmeldingIDerSomKanPåminnes)
        }
    }

    private fun hentMottatteDialogmeldinger(saksnummer: String): List<FellesDialogmeldingDto> {
        val mottatteDialogmeldinger = mottattDialogmeldingRepository.hentForSaksnummer(saksnummer)

        return mottatteDialogmeldinger.map { it.tilFellesDialogmeldingDto() }
    }

    fun hentAvbruttePåminnelserForSak(saksnummer: String): List<AvbruttPåminnelse> {
        // TODO 2736: Filtrer på L40-forespørsel med status AVBRUTT og lag liste
        //   For hvert treff:
        //     Filtrer på de hvor påminnelsesdato IKKE er nådd eller passert
        //       For hvert treff:
        //         Hent siste entry fra påminnelsehistorikk per påminnelse
        //         Kombiner data fra dialogmelding med tilhørende påminnelse og påminnelsehistorikk for å lage
        //           en liste av AvbruttPåminnelse.
        //
        // - Test case 1: SENDT etter dato, AVBRUTT etter dato, PLANLAGT etter dato - resulterer i 0 treff
        // - Test case 2: AVBRUTT før dato x2, PLANLAGT før dato - 2 treff

        if (!unleash.isEnabled(FeatureToggles.BackendVisningAvbruttPaaminnelseDialog)) {
            return emptyList()
        }

        val sendteDialogmeldinger = dialogmeldingRepository.hentForSaksnummer(saksnummer)
        val forespørslerDialogmeldingUuid = sendteDialogmeldinger
            .filter { it.dokumentasjonType == DokumentasjonType.L40 }
            .map { it.dialogmeldingUuid }

        val påminnelser = påminnelseRepository.hentPåminnelseForDialogmeldinger(
            forespørslerDialogmeldingUuid
        )
        val relevantePåminnelserIDer = påminnelser
            .filter { it.status == PåminnelseStatus.AVBRUTT }
            .filter { !it.erPåminnelseDatoNåddEllerPassert() }
            .mapNotNull { it.id }

        val sendteDialogmeldingerMap = sendteDialogmeldinger.associateBy { it.dialogmeldingUuid }
        val påminnelserMap = påminnelser.associateBy { it.id }
        val relevantHistorikk = påminnelseHistorikkRepository.hentHistorikkForPåminnelserSisteHendelse(
            relevantePåminnelserIDer
        )
        val avbruttePåminnelser = relevantHistorikk
            .filter { it.påminnelseStatus == PåminnelseStatus.AVBRUTT }
            .map { påminnelseHistorikk ->
                val påminnelse = påminnelserMap[påminnelseHistorikk.påminnelseId]
                val dialogmelding = sendteDialogmeldingerMap[påminnelse!!.dialogmeldingId]!!
                AvbruttPåminnelse(
                    avbruttAv = påminnelseHistorikk.opprettetAv.ident,
                    avbruttTidspunkt = påminnelseHistorikk.hendelseTidspunkt,
                    navnBehandler = dialogmelding.behandlerNavn,
                    tidspunktOpprinneligForespørsel = dialogmelding.opprettet,
                    bestillingId = dialogmelding.dialogmeldingUuid,
                    behandlingsReferanse = dialogmelding.behandlingsReferanse
                )
        }
        return avbruttePåminnelser
    }

    fun hentLegeerklæringForespørslerForSakUtenSjekkManuellPåminnelse(
        behandlingsReferanse: BehandlingReferanse
    ): List<FellesDialogmeldingDto> {
        val legeerklæringForespørsler = dialogmeldingRepository.hentBestillingerForDokumentasjonstyper(
            behandlingsReferanse,
            listOf(DokumentasjonType.L40)
        )

        return legeerklæringForespørsler.map { it.tilFellesDialogmeldingDto(emptyMap<UUID, LocalDateTime>()) }
    }

    private fun utledKanSendeManuellPåminnelseMedDato(
        dialogmeldingForespørsler: List<DialogmeldingFullRecord>
    ): Map<UUID, LocalDateTime?> {
        val påminnelser = påminnelseRepository.hentPåminnelseForDialogmeldinger(
            dialogmeldingForespørsler.map { it.dialogmeldingUuid }
        )

        // Antagelse: At det opprettes en automatisk påminnelse for hver forespørsel om L40.
        return påminnelser
            .filter { påminnelse ->
                påminnelse.erPåminnelseDatoNåddEllerPassert() &&
                påminnelse.status != PåminnelseStatus.PLANLAGT &&
                !påminnelse.erForespørselSendtSisteAntallDager(MINSTE_ANTALL_DØGN_SIDEN_FORRIGE_PÅMINNELSE)
            }
            .associate { it.dialogmeldingId to it.sisteForespørselSendt }
    }

    // TODO 2522: Bruk av denne ved henting kan fjernes i fremtiden hvis vi setter et tak på hvor lenge man kan purre
    //  etter at en forespørsel er sendt, f.eks. 5 uker, slik at vi kan være sikre på at alle aktive
    //  forespørsler om L40 vil ha fått et påminnelseobjekt ved opprettelse.
    // TODO 2522: Alternativt å lage en jobb som oppretter Påminnelserader for de L40-forespørslene som mangler dette,
    //  da kan i så fall denne droppes mye tidligere.
    private fun leggTilManglendePåminnelser(
        legeerklæringForespørsler: List<DialogmeldingFullRecord>
    ) {
        val eksisterendePåminnelserUUIDer = påminnelseRepository.hentPåminnelseForDialogmeldinger(
            legeerklæringForespørsler.map { it.dialogmeldingUuid }
        ).associateBy { it.dialogmeldingId }

        val forespørslerUtenPåminnelseRad = legeerklæringForespørsler
            .filter { !eksisterendePåminnelserUUIDer.contains(it.dialogmeldingUuid) }

        val nyePåminnelser = forespørslerUtenPåminnelseRad.map { legeerklæring ->
            legeerklæring.tilPåminnelseRecord()
        }

        påminnelseRepository.opprettPåminnelseListeEllerOppdaterStatus(nyePåminnelser)
    }
}