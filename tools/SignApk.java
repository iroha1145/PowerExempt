import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import com.android.apksig.KeyConfig;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.List;

/** 对齐并签名。用法：SignApk 未签名.apk 输出.apk 密钥库 密码文件 minSdk */
public class SignApk {
    private static final String ALIAS = "powerexempt";

    public static void main(String[] args) throws Exception {
        char[] password = Files.readString(Path.of(args[3])).strip().toCharArray();
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(args[2])) {
            store.load(in, password);
        }
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder(ALIAS,
                new KeyConfig.Jca((PrivateKey) store.getKey(ALIAS, password)), List.of((X509Certificate) store.getCertificate(ALIAS))).build();
        File output = new File(args[1]);
        new ApkSigner.Builder(List.of(signer)).setInputApk(new File(args[0])).setOutputApk(output)
                .setMinSdkVersion(Integer.parseInt(args[4])).setV1SigningEnabled(false).build().sign();
        ApkVerifier.Result result = new ApkVerifier.Builder(output).build().verify();
        if (!result.isVerified()) throw new IllegalStateException("签名校验没有通过：" + result.getErrors());
        System.out.println("签名校验通过，v2=" + result.isVerifiedUsingV2Scheme() + " v3=" + result.isVerifiedUsingV3Scheme());
    }
}
