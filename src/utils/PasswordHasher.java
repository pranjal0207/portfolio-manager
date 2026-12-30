package utils;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Salted PBKDF2-HMAC-SHA256 password hashes, stored as "pbkdf2:iterations:salt:hash".
 */
public final class PasswordHasher {
  private static final int ITERATIONS = 600_000;

  private PasswordHasher() { }

  public static String hash(String password) {
    byte[] salt = new byte[16];
    new SecureRandom().nextBytes(salt);
    Base64.Encoder base64 = Base64.getEncoder();
    return "pbkdf2:" + ITERATIONS + ":" + base64.encodeToString(salt) + ":"
            + base64.encodeToString(derive(password, salt, ITERATIONS));
  }

  /** False for a wrong password and for anything that is not one of our hashes. */
  public static boolean matches(String password, String stored) {
    String[] parts = stored.split(":");
    if (parts.length != 4 || !parts[0].equals("pbkdf2")) {
      return false;
    }
    Base64.Decoder base64 = Base64.getDecoder();
    return MessageDigest.isEqual(base64.decode(parts[3]),
            derive(password, base64.decode(parts[2]), Integer.parseInt(parts[1])));
  }

  private static byte[] derive(String password, byte[] salt, int iterations) {
    try {
      PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e); // every Java runtime ships this algorithm
    }
  }
}
