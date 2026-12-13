package bo.lienzos.amigosecreto.core;

import java.util.regex.Pattern;

public final class PhoneNormalizer {

    private static final Pattern BOLIVIA_LOCAL = Pattern.compile("^[67]\\d{7}$");
    private static final Pattern E164 = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private PhoneNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException(
                    "Escribe un celular boliviano de 8 dígitos o un número internacional con + y código de país.");
        }
        String phone = raw.trim().replaceAll("[\\s()\\-]", "");
        if (BOLIVIA_LOCAL.matcher(phone).matches()) {
            phone = "+591" + phone;
        }
        if (!E164.matcher(phone).matches()) {
            throw new IllegalArgumentException(
                    "Escribe un celular boliviano de 8 dígitos o un número internacional con + y código de país.");
        }
        return phone;
    }

    public static String digitsOnly(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[^0-9]", "");
    }

    public static boolean samePhone(String a, String b) {
        String da = digitsOnly(a);
        String db = digitsOnly(b);
        if (da.isEmpty() || db.isEmpty()) {
            return false;
        }
        if (da.equals(db)) {
            return true;
        }
        if (da.length() >= 8 && db.length() >= 8) {
            return da.substring(da.length() - 8).equals(db.substring(db.length() - 8));
        }
        return false;
    }
}
