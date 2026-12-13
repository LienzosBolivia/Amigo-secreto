package bo.lienzos.amigosecreto.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public final class SecretSantaDraw {

    private static final int MAX_BACKTRACK_STEPS = 250000;

    private SecretSantaDraw() {
    }

    public static final class Participant {
        private final String id;
        private final String name;
        private final String phone;

        public Participant(String id, String name, String phone) {
            this.id = id;
            this.name = name;
            this.phone = phone;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getPhone() {
            return phone;
        }
    }

    public static final class Exclusion {
        private final String giverId;
        private final String receiverId;

        public Exclusion(String giverId, String receiverId) {
            this.giverId = giverId;
            this.receiverId = receiverId;
        }

        public String getGiverId() {
            return giverId;
        }

        public String getReceiverId() {
            return receiverId;
        }
    }

    public static final class Assignment {
        private final Participant giver;
        private final Participant receiver;

        public Assignment(Participant giver, Participant receiver) {
            this.giver = giver;
            this.receiver = receiver;
        }

        public Participant getGiver() {
            return giver;
        }

        public Participant getReceiver() {
            return receiver;
        }
    }

    public static List<Participant> parseBulkList(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("Pega al menos una línea con formato Nombre, Celular.");
        }
        String[] lines = text.split("\\r?\\n");
        List<Participant> parsed = new ArrayList<Participant>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            int lineNum = i + 1;
            String[] parts = splitLine(line);
            if (parts == null) {
                throw new IllegalArgumentException(
                        "Línea " + lineNum + " sin separador válido. Usa: Nombre, Celular");
            }
            String name = parts[0].trim();
            String rawPhone = parts[1].trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Falta el nombre en la línea " + lineNum + ".");
            }
            try {
                String normalized = PhoneNormalizer.normalize(rawPhone);
                parsed.add(new Participant(UUID.randomUUID().toString(), name, normalized));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Celular inválido en la línea " + lineNum + " (" + name + "): " + e.getMessage());
            }
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("No se encontraron participantes válidos.");
        }
        return parsed;
    }

    private static String[] splitLine(String line) {
        int idx = line.indexOf(',');
        if (idx >= 0) {
            return new String[]{line.substring(0, idx), line.substring(idx + 1)};
        }
        idx = line.indexOf(';');
        if (idx >= 0) {
            return new String[]{line.substring(0, idx), line.substring(idx + 1)};
        }
        idx = line.indexOf(':');
        if (idx >= 0) {
            return new String[]{line.substring(0, idx), line.substring(idx + 1)};
        }
        idx = line.indexOf(" - ");
        if (idx >= 0) {
            return new String[]{line.substring(0, idx), line.substring(idx + 3)};
        }
        idx = line.indexOf('-');
        if (idx >= 0) {
            return new String[]{line.substring(0, idx), line.substring(idx + 1)};
        }
        return null;
    }

    public static void validateParticipants(List<Participant> participants) {
        if (participants == null || participants.size() < 3) {
            throw new IllegalArgumentException("Agrega al menos 3 participantes para hacer el sorteo.");
        }
        Set<String> seenNames = new HashSet<String>();
        Set<String> seenPhones = new HashSet<String>();
        for (int i = 0; i < participants.size(); i++) {
            Participant p = participants.get(i);
            String name = p.getName() == null ? "" : p.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Todos los participantes deben tener nombre.");
            }
            String normalizedName = name.toLowerCase(Locale.ROOT);
            if (!seenNames.add(normalizedName)) {
                throw new IllegalArgumentException("Hay un nombre repetido: " + name + ".");
            }
            String normalizedPhone = PhoneNormalizer.normalize(p.getPhone());
            if (!seenPhones.add(normalizedPhone)) {
                throw new IllegalArgumentException("Hay un celular repetido: " + normalizedPhone + ".");
            }
        }
    }

    public static List<Assignment> generateAssignments(
            List<Participant> participants,
            List<Exclusion> exclusions,
            Random rng) {
        validateParticipants(participants);
        if (rng == null) {
            throw new IllegalArgumentException("Se requiere un generador aleatorio.");
        }

        int n = participants.size();
        Map<String, Integer> indexById = new HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            indexById.put(participants.get(i).getId(), Integer.valueOf(i));
        }

        boolean[][] allowed = new boolean[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                allowed[i][j] = (i != j);
            }
        }

        if (exclusions != null) {
            for (int i = 0; i < exclusions.size(); i++) {
                Exclusion ex = exclusions.get(i);
                Integer gIdx = indexById.get(ex.getGiverId());
                Integer rIdx = indexById.get(ex.getReceiverId());
                if (gIdx != null && rIdx != null) {
                    allowed[gIdx.intValue()][rIdx.intValue()] = false;
                }
            }
        }

        final List<List<Integer>> candidateLists = new ArrayList<List<Integer>>(n);
        List<Integer> order = new ArrayList<Integer>(n);
        for (int i = 0; i < n; i++) {
            List<Integer> candidates = new ArrayList<Integer>();
            for (int j = 0; j < n; j++) {
                if (allowed[i][j]) {
                    candidates.add(Integer.valueOf(j));
                }
            }
            if (candidates.isEmpty()) {
                throw new IllegalArgumentException(
                        participants.get(i).getName() + " no tiene a quién regalar con las restricciones actuales.");
            }
            Collections.shuffle(candidates, rng);
            candidateLists.add(candidates);
            order.add(Integer.valueOf(i));
        }

        // Randomize tie-breaking then sort by most constrained giver first (MRV)
        Collections.shuffle(order, rng);
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Integer.compare(
                        candidateLists.get(a.intValue()).size(),
                        candidateLists.get(b.intValue()).size());
            }
        });

        int[] assignedReceiver = new int[n];
        for (int i = 0; i < n; i++) {
            assignedReceiver[i] = -1;
        }
        boolean[] receiverUsed = new boolean[n];
        int[] steps = new int[]{0};

        boolean solved = backtrack(0, order, candidateLists, receiverUsed, assignedReceiver, steps);
        if (!solved) {
            throw new IllegalArgumentException(
                    "No existe una combinación válida con las restricciones actuales. Quita alguna restricción e inténtalo de nuevo.");
        }

        List<Assignment> result = new ArrayList<Assignment>(n);
        for (int i = 0; i < n; i++) {
            result.add(new Assignment(participants.get(i), participants.get(assignedReceiver[i])));
        }
        return result;
    }

    private static boolean backtrack(
            int depth,
            List<Integer> order,
            List<List<Integer>> candidateLists,
            boolean[] receiverUsed,
            int[] assignedReceiver,
            int[] steps) {
        if (depth == order.size()) {
            return true;
        }
        if (steps[0] >= MAX_BACKTRACK_STEPS) {
            return false;
        }
        steps[0]++;

        int giverIdx = order.get(depth).intValue();
        List<Integer> candidates = candidateLists.get(giverIdx);
        for (int i = 0; i < candidates.size(); i++) {
            int recIdx = candidates.get(i).intValue();
            if (!receiverUsed[recIdx]) {
                receiverUsed[recIdx] = true;
                assignedReceiver[giverIdx] = recIdx;
                if (backtrack(depth + 1, order, candidateLists, receiverUsed, assignedReceiver, steps)) {
                    return true;
                }
                assignedReceiver[giverIdx] = -1;
                receiverUsed[recIdx] = false;
            }
        }
        return false;
    }

    public static String renderMessage(String template, Participant giver, Participant receiver) {
        if (template == null || template.trim().isEmpty()) {
            throw new IllegalArgumentException("La plantilla del mensaje no puede estar vacía.");
        }
        if (!template.contains("{asignado}")) {
            throw new IllegalArgumentException("La plantilla debe incluir {asignado} para indicar el amigo secreto.");
        }
        return template.trim()
                .replace("{nombre}", giver.getName())
                .replace("{asignado}", receiver.getName());
    }
}
