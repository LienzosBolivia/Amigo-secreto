package bo.lienzos.amigosecreto.tests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import bo.lienzos.amigosecreto.core.PhoneNormalizer;
import bo.lienzos.amigosecreto.core.SecretSantaDraw;
import bo.lienzos.amigosecreto.core.SecretSantaDraw.Assignment;
import bo.lienzos.amigosecreto.core.SecretSantaDraw.Exclusion;
import bo.lienzos.amigosecreto.core.SecretSantaDraw.Participant;
import bo.lienzos.amigosecreto.core.SmsCleanupMatcher;
import bo.lienzos.amigosecreto.core.SmsPartTracker;
import bo.lienzos.amigosecreto.core.SmsPartTracker.Outcome;

public final class AmigoSecretoTests {

    private static int passed = 0;

    public static void main(String[] args) {
        testPhoneNormalizer();
        testBulkParsing();
        testParticipantValidation();
        testSecretSantaDraw200Runs();
        testImpossibleExclusions();
        testRenderMessage();
        testSmsCleanupMatcher();
        testSmsPartTracker();
        System.out.println("OK: " + passed + " pruebas unitarias superadas.");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Fallo: " + msg);
        }
        passed++;
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Fallo [" + msg + "]: esperado=" + expected + " actual=" + actual);
        }
        passed++;
    }

    private static void assertThrowsIllegalArg(Runnable fn, String msg) {
        boolean threw = false;
        try {
            fn.run();
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw, msg);
    }

    private static void testPhoneNormalizer() {
        assertEquals("+59170000000", PhoneNormalizer.normalize("7000 0000"), "Bolivia 7xxx");
        assertEquals("+59161234567", PhoneNormalizer.normalize("(612)-34567"), "Bolivia 6xxx");
        assertEquals("+5491112345678", PhoneNormalizer.normalize("+54 (911) 1234-5678"), "Internacional");

        String[] bad = new String[]{null, "", "123", "50000000", "70000000,71111111", "javascript:1"};
        for (int i = 0; i < bad.length; i++) {
            final String input = bad[i];
            assertThrowsIllegalArg(new Runnable() {
                @Override
                public void run() {
                    PhoneNormalizer.normalize(input);
                }
            }, "Debe rechazar teléfono inválido: " + input);
        }

        assertTrue(PhoneNormalizer.samePhone("70000000", "+59170000000"), "samePhone local vs +591");
        assertTrue(PhoneNormalizer.samePhone("591 7000-0000", "+59170000000"), "samePhone 591 vs +591");
        assertTrue(!PhoneNormalizer.samePhone("70000000", "70000001"), "samePhone distinto");
    }

    private static void testBulkParsing() {
        String text = "\nAna, 70000001\nLuis; 6000-0002\nCarla: +59170000003\nDiego - 7000 0004\n";
        List<Participant> parsed = SecretSantaDraw.parseBulkList(text);
        assertEquals(4, parsed.size(), "parseBulkList count");
        assertEquals("Ana", parsed.get(0).getName(), "name 0");
        assertEquals("+59170000001", parsed.get(0).getPhone(), "phone 0");
        assertEquals("+59160000002", parsed.get(1).getPhone(), "phone 1");
        assertEquals("+59170000003", parsed.get(2).getPhone(), "phone 2");
        assertEquals("+59170000004", parsed.get(3).getPhone(), "phone 3");

        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.parseBulkList("Ana 70000001");
            }
        }, "Debe fallar sin separador");

        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.parseBulkList("Ana, 123");
            }
        }, "Debe fallar con teléfono inválido");
    }

    private static void testParticipantValidation() {
        final List<Participant> two = Arrays.asList(
                new Participant("1", "Ana", "+59170000001"),
                new Participant("2", "Luis", "+59170000002"));
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.validateParticipants(two);
            }
        }, "Menos de 3 participantes");

        final List<Participant> dupNames = Arrays.asList(
                new Participant("1", "Ana", "+59170000001"),
                new Participant("2", "ana", "+59170000002"),
                new Participant("3", "Luis", "+59170000003"));
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.validateParticipants(dupNames);
            }
        }, "Nombres duplicados sin importar mayúsculas");

        final List<Participant> dupPhones = Arrays.asList(
                new Participant("1", "Ana", "70000001"),
                new Participant("2", "Carla", "+59170000001"),
                new Participant("3", "Luis", "+59170000003"));
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.validateParticipants(dupPhones);
            }
        }, "Teléfonos normalizados duplicados");
    }

    private static void testSecretSantaDraw200Runs() {
        List<Participant> list = Arrays.asList(
                new Participant("A", "Ana", "+59170000001"),
                new Participant("B", "Beto", "+59170000002"),
                new Participant("C", "Carla", "+59170000003"),
                new Participant("D", "Diego", "+59170000004"),
                new Participant("E", "Elena", "+59170000005"),
                new Participant("F", "Fabio", "+59170000006"));
        List<Exclusion> exclusions = Arrays.asList(
                new Exclusion("A", "B"),
                new Exclusion("B", "A"),
                new Exclusion("C", "D"),
                new Exclusion("D", "C"));
        Set<String> forbidden = new HashSet<String>(Arrays.asList("A->B", "B->A", "C->D", "D->C"));

        for (int seed = 1; seed <= 200; seed++) {
            List<Assignment> assignments = SecretSantaDraw.generateAssignments(list, exclusions, new Random(seed));
            assertEquals(6, assignments.size(), "Tamaño sorteo seed " + seed);
            Set<String> givers = new HashSet<String>();
            Set<String> receivers = new HashSet<String>();
            for (int i = 0; i < assignments.size(); i++) {
                Assignment a = assignments.get(i);
                String gId = a.getGiver().getId();
                String rId = a.getReceiver().getId();
                assertTrue(!gId.equals(rId), "Sin autoasignación");
                assertTrue(!forbidden.contains(gId + "->" + rId), "Respeta exclusiones");
                givers.add(gId);
                receivers.add(rId);
            }
            assertEquals(6, givers.size(), "Todos regalan una vez");
            assertEquals(6, receivers.size(), "Todos reciben una vez");
        }
    }

    private static void testImpossibleExclusions() {
        final List<Participant> three = Arrays.asList(
                new Participant("A", "Ana", "+59170000001"),
                new Participant("B", "Beto", "+59170000002"),
                new Participant("C", "Carla", "+59170000003"));
        // A cannot give to B or C -> impossible
        final List<Exclusion> impossible1 = Arrays.asList(
                new Exclusion("A", "B"),
                new Exclusion("A", "C"));
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.generateAssignments(three, impossible1, new Random(42));
            }
        }, "Exclusiones dejan sin opciones a A");

        // A->B blocked and B->C blocked means A->C, B->A, C->B is unique valid; if we also block C->B, impossible
        final List<Exclusion> impossible2 = Arrays.asList(
                new Exclusion("A", "B"),
                new Exclusion("B", "C"),
                new Exclusion("C", "B"));
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.generateAssignments(three, impossible2, new Random(42));
            }
        }, "Nadie puede regalar a B");
    }

    private static void testRenderMessage() {
        final Participant g = new Participant("1", "Ana", "+59170000001");
        final Participant r = new Participant("2", "Luis", "+59170000002");
        String rendered = SecretSantaDraw.renderMessage(
                "Hola {nombre}, te tocó {asignado}.", g, r);
        assertEquals("Hola Ana, te tocó Luis.", rendered, "renderMessage");

        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                SecretSantaDraw.renderMessage("Hola {nombre}", g, r);
            }
        }, "Plantilla sin {asignado} debe fallar");
    }

    private static void testSmsCleanupMatcher() {
        long base = 1700000000000L;
        String body = "Hola Ana, te tocó Luis.";
        // TYPE_SENT = 2, TYPE_OUTBOX = 4
        assertTrue(
                SmsCleanupMatcher.matchesSentRecord(2, base + 1000L, "70000001", body, "+59170000001", body, base),
                "Coincide registro enviado por OEM");
        assertTrue(
                SmsCleanupMatcher.matchesSentRecord(4, base, "+59170000001", body, "+59170000001", body, base),
                "Coincide outbox en minDate");
        assertTrue(
                !SmsCleanupMatcher.matchesSentRecord(1, base + 1000L, "+59170000001", body, "+59170000001", body, base),
                "NUNCA debe borrar TYPE_INBOX (1)");
        assertTrue(
                !SmsCleanupMatcher.matchesSentRecord(2, base - 1L, "+59170000001", body, "+59170000001", body, base),
                "No borra registros anteriores");
        assertTrue(
                !SmsCleanupMatcher.matchesSentRecord(2, base + 1000L, "+59170000001", "Otro texto", "+59170000001", body, base),
                "No borra si el texto difiere");
        assertTrue(
                !SmsCleanupMatcher.matchesSentRecord(2, base + 1000L, "+59170000009", body, "+59170000001", body, base),
                "No borra si el teléfono difiere");
    }

    private static void testSmsPartTracker() {
        SmsPartTracker tracker = new SmsPartTracker();

        // 1. Single-part success + duplicate callback from dual receivers ignored
        tracker.expect("s1", 1);
        Outcome o1 = tracker.recordSentPart("s1", 0, 1, true, -1, -1);
        assertTrue(o1.shouldNotify() && o1.isSuccess(), "1-parte éxito notifica");
        Outcome o1Dup = tracker.recordSentPart("s1", 0, 1, true, -1, -1);
        assertTrue(!o1Dup.shouldNotify(), "1-parte duplicada se ignora");

        // 2. Single-part failure + duplicate ignored
        tracker.expect("f1", 1);
        Outcome of1 = tracker.recordSentPart("f1", 0, 1, false, 1, 21);
        assertTrue(of1.shouldNotify() && !of1.isSuccess(), "1-parte fallo notifica");
        assertEquals(Integer.valueOf(1), Integer.valueOf(of1.getResultCode()), "resultCode fallo");
        assertEquals(Integer.valueOf(21), Integer.valueOf(of1.getRadioErrorCode()), "radioErrorCode fallo");
        Outcome of1Dup = tracker.recordSentPart("f1", 0, 1, false, 1, 21);
        assertTrue(!of1Dup.shouldNotify(), "1-parte fallo duplicado se ignora");

        // 3. 2-part success where partIndex 0 arrives twice; completes only on partIndex 1
        tracker.expect("m2", 2);
        Outcome m2p0 = tracker.recordSentPart("m2", 0, 2, true, -1, -1);
        assertTrue(!m2p0.shouldNotify(), "2-partes parte 0 no notifica aún");
        Outcome m2p0Dup = tracker.recordSentPart("m2", 0, 2, true, -1, -1);
        assertTrue(!m2p0Dup.shouldNotify(), "2-partes parte 0 duplicada no completa prematuramente");
        Outcome m2p1 = tracker.recordSentPart("m2", 1, 2, true, -1, -1);
        assertTrue(m2p1.shouldNotify() && m2p1.isSuccess(), "2-partes parte 1 sí notifica");

        // 4. 2-part fast-fail on part 0; late part 1 ignored
        tracker.expect("mf0", 2);
        Outcome mf0 = tracker.recordSentPart("mf0", 0, 2, false, 4, -1);
        assertTrue(mf0.shouldNotify() && !mf0.isSuccess(), "2-partes falla rápido en parte 0");
        Outcome mf0Late = tracker.recordSentPart("mf0", 1, 2, true, -1, -1);
        assertTrue(!mf0Late.shouldNotify(), "Parte tardía tras fallo se ignora");

        // 5. 2-part part 0 ok, part 1 fails
        tracker.expect("mf1", 2);
        Outcome mf1p0 = tracker.recordSentPart("mf1", 0, 2, true, -1, -1);
        assertTrue(!mf1p0.shouldNotify(), "mf1 parte 0 espera");
        Outcome mf1p1 = tracker.recordSentPart("mf1", 1, 2, false, 2, -1);
        assertTrue(mf1p1.shouldNotify() && !mf1p1.isSuccess(), "mf1 parte 1 falla inmediatamente");

        // 6. Late RESULT_OK arriving without cancel() still notifies success
        tracker.expect("late1", 1);
        Outcome lateOk = tracker.recordSentPart("late1", 0, 1, true, -1, -1);
        assertTrue(lateOk.shouldNotify() && lateOk.isSuccess(), "Confirmación tardía sin cancel sí notifica");

        // 7. Explicit cancel(oldSendId) suppresses stale callbacks from superseded attempts
        tracker.expect("old1", 1);
        tracker.cancel("old1");
        Outcome oldLate = tracker.recordSentPart("old1", 0, 1, true, -1, -1);
        assertTrue(!oldLate.shouldNotify(), "Callback tras cancel explícito se ignora");
    }
}
