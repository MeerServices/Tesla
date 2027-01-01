package nl.meerservices.tesla;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Versleutelt de kennismaking met de koppelcode. De hulpservers zien dus geen adressen en kunnen niet meekijken. */
final class Sleutel {
    final String kanaal;
    private final SecretKeySpec sleutel;

    static String schoon(String code) { return code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", ""); }

    Sleutel(String code) throws GeneralSecurityException {
        byte[] r = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(
            new PBEKeySpec(schoon(code).toCharArray(), "meertesla-1".getBytes(StandardCharsets.UTF_8), 200000, 384)).getEncoded();
        sleutel = new SecretKeySpec(Arrays.copyOf(r, 32), "AES");
        StringBuilder b = new StringBuilder("meertesla/");
        for (int i = 32; i < 48; i++) b.append(String.format(Locale.ROOT, "%02x", r[i]));
        kanaal = b.toString();
    }

    String dicht(String tekst) throws GeneralSecurityException {
        Deflater d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        d.setInput(tekst.getBytes(StandardCharsets.UTF_8));
        d.finish();
        ByteArrayOutputStream uit = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) uit.write(buf, 0, d.deflate(buf));
        d.end();
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, sleutel, new GCMParameterSpec(128, iv));
        byte[] g = c.doFinal(uit.toByteArray()), alles = Arrays.copyOf(iv, 12 + g.length);
        System.arraycopy(g, 0, alles, 12, g.length);
        return Base64.getEncoder().encodeToString(alles);
    }

    String open(String bericht) throws GeneralSecurityException, DataFormatException {
        byte[] a = Base64.getDecoder().decode(bericht);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, sleutel, new GCMParameterSpec(128, a, 0, 12));
        byte[] in = c.doFinal(a, 12, a.length - 12);
        Inflater i = new Inflater(true);
        i.setInput(Arrays.copyOf(in, in.length + 1));            // extra byte is nodig zonder zlib-kop
        ByteArrayOutputStream uit = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!i.finished() && uit.size() < 200000) {
            int n = i.inflate(buf);
            if (n == 0 && (i.needsInput() || i.needsDictionary())) break;
            uit.write(buf, 0, n);
        }
        i.end();
        return new String(uit.toByteArray(), StandardCharsets.UTF_8);
    }
}
