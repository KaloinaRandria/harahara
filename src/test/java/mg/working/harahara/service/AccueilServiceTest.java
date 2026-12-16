package mg.working.harahara.service;

import mg.working.harahara.dto.TableauAccueil.Production;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Calculs du tableau de bord qui ne dependent pas de la base. */
class AccueilServiceTest {

    @Test
    void moisEnCoursCompareAuxMemesJoursDuMoisPrecedent() {
        verifier("2026-12-01", "2026-12-16", "2026-11-01", "2026-11-16");
    }

    @Test
    void moisEntierCompareAuMoisEntierPrecedent() {
        verifier("2026-09-01", "2026-09-30", "2026-08-01", "2026-08-31");
        verifier("2026-03-01", "2026-03-31", "2026-02-01", "2026-02-28");
    }

    @Test
    void trimestreCompareAuTrimestrePrecedent() {
        verifier("2026-10-01", "2026-12-16", "2026-07-01", "2026-09-16");
        verifier("2026-01-01", "2026-03-31", "2025-10-01", "2025-12-31");
    }

    @Test
    void anneeCompareeALAnneePrecedente() {
        verifier("2026-01-01", "2026-12-16", "2025-01-01", "2025-12-16");
    }

    @Test
    void autrePeriodeCompareeAuxJoursJusteAvant() {
        verifier("2026-12-10", "2026-12-16", "2026-12-03", "2026-12-09");
        verifier("2026-12-16", "2026-12-16", "2026-12-15", "2026-12-15");
    }

    @Test
    void evolutionSansReferenceNonCalculee() {
        assertNull(AccueilService.evolution(BigDecimal.TEN, BigDecimal.ZERO));
        assertNull(AccueilService.evolution(BigDecimal.TEN, new BigDecimal("-5")));
        assertEquals(new BigDecimal("-25.0"),
                AccueilService.evolution(new BigDecimal("75"), new BigDecimal("100")));
    }

    @Test
    void tauxDeRebut() {
        assertNull(new Production(0, BigDecimal.ZERO, BigDecimal.ZERO).tauxRebut());
        assertEquals(new BigDecimal("5.0"),
                new Production(2, new BigDecimal("19"), BigDecimal.ONE).tauxRebut());
        assertEquals(new BigDecimal("100.0"), new Production(1, BigDecimal.ZERO, BigDecimal.ONE).tauxRebut());
    }

    private static void verifier(String du, String au, String duAttendu, String auAttendu) {
        assertArrayEquals(new LocalDate[]{LocalDate.parse(duAttendu), LocalDate.parse(auAttendu)},
                AccueilService.periodePrecedente(LocalDate.parse(du), LocalDate.parse(au)));
    }
}
