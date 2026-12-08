import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

/**
 * Signs an APK with the app's release key (APK Signature Scheme v2 + v3, zip alignment kept),
 * then verifies it and prints the signer's SHA-256 fingerprint. For APKs built without the
 * SIGNING_* secrets (see README). Needs Google's apksig library (com.android.tools.build:apksig
 * from maven.google.com):
 *
 *   java -cp apksig.jar tools/SignApk.java release.jks password.txt in.apk out.apk
 */
public class SignApk {
    public static void main(String[] a) throws Exception {
        char[] pw = new String(Files.readAllBytes(new File(a[1]).toPath())).trim().toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream in = new FileInputStream(a[0])) { ks.load(in, pw); }
        PrivateKey key = (PrivateKey) ks.getKey("release", pw);
        List<X509Certificate> certs = new ArrayList<>();
        for (Certificate c : ks.getCertificateChain("release")) certs.add((X509Certificate) c);
        ApkSigner.SignerConfig config = new ApkSigner.SignerConfig.Builder("release", key, certs, false).build();
        new ApkSigner.Builder(List.of(config))
            .setInputApk(new File(a[2]))
            .setOutputApk(new File(a[3]))
            .setMinSdkVersion(36)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setAlignmentPreserved(true)
            .build()
            .sign();
        ApkVerifier.Result r = new ApkVerifier.Builder(new File(a[3])).build().verify();
        System.out.println("verified=" + r.isVerified() + " v2=" + r.isVerifiedUsingV2Scheme() + " v3=" + r.isVerifiedUsingV3Scheme());
        for (X509Certificate c : r.getSignerCertificates()) {
            StringBuilder sb = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(c.getEncoded())) sb.append(String.format("%02X:", b));
            System.out.println("signer SHA-256 " + sb.substring(0, sb.length() - 1));
        }
        for (Object e : r.getErrors()) System.out.println("error " + e);
        for (Object w : r.getWarnings()) System.out.println("warning " + w);
    }
}
