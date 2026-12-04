import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.util.Base64;

/**
 * 直播互动助手——授权密钥工具。只在你自己的电脑上用，私钥绝不要放进 App、不要上传、不要发给别人。
 *
 * 用法（在 tools/license 目录下）：
 *   java License.java genkeys
 *       生成一对钥匙：license-private.key（私钥，保管好、备份好）、license-public.key（公钥，填进 App）。
 *       已存在时不覆盖，避免误删把旧密钥作废。
 *
 *   java License.java pub
 *       打印公钥（base64），贴到 app 的 LicenseKey.PUBLIC_KEY 里。
 *
 *   java License.java issue <编号> <设备号> [有效期]
 *       签发一个绑定设备的密钥。<编号> 是你自己记的流水号（整数）；<设备号> 是用户在 App 解锁页
 *       看到的「本机设备号」（形如 A1B2-C3D4，横线可有可无）。只有那台手机能用这个密钥。
 *       设备号写 any（或 0）表示不绑定、任意设备可用（给自己或测试用）。
 *       有效期可省略（永久），或写 YYYY-MM-DD（当天结束失效），或写 +天数（如 +30 表示 30 天后）。
 *       例： java License.java issue 1 A1B2-C3D4
 *            java License.java issue 42 A1B2-C3D4 2027-12-31
 *            java License.java issue 7 any +30
 *
 *   java License.java batch <起始编号> <个数> [有效期]
 *       一次签发多个「不绑定设备」的通用密钥（任意手机可用）。绑定设备的请用 issue 一个个签。
 *       例： java License.java batch 1 10
 */
public final class License {

    private static final Path PRIVATE_FILE = Path.of("license-private.key");
    private static final Path PUBLIC_FILE = Path.of("license-public.key");
    private static final String CURVE = "secp256r1";
    private static final String SIG_ALG = "SHA256withECDSA";

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("用法见文件顶部注释：genkeys | pub | issue <编号> [有效期] | batch <起始编号> <个数> [有效期]");
            return;
        }
        switch (args[0]) {
            case "genkeys" -> genkeys();
            case "pub" -> System.out.println(readText(PUBLIC_FILE));
            case "issue" -> {
                int id = Integer.parseInt(args[1]);
                int deviceTag = parseDevice(args[2]);
                int expiryDay = parseExpiry(args.length > 3 ? args[3] : null);
                System.out.println(issue(id, expiryDay, deviceTag));
            }
            case "batch" -> {
                int start = Integer.parseInt(args[1]);
                int count = Integer.parseInt(args[2]);
                int expiryDay = parseExpiry(args.length > 3 ? args[3] : null);
                for (int i = 0; i < count; i++) {
                    int id = start + i;
                    System.out.println("#" + id + "  " + issue(id, expiryDay, 0));
                }
            }
            default -> System.out.println("不认识的命令：" + args[0]);
        }
    }

    private static void genkeys() throws Exception {
        if (Files.exists(PRIVATE_FILE) || Files.exists(PUBLIC_FILE)) {
            System.out.println("钥匙文件已存在，没有覆盖。想重新生成，请先手动删除 "
                + PRIVATE_FILE + " 和 " + PUBLIC_FILE + "（注意：旧密钥会全部作废）。");
            return;
        }
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec(CURVE));
        KeyPair pair = gen.generateKeyPair();
        writeText(PRIVATE_FILE, Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        writeText(PUBLIC_FILE, Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        System.out.println("已生成 " + PRIVATE_FILE + " 和 " + PUBLIC_FILE);
        System.out.println("把下面这行公钥填进 app 的 LicenseKey.PUBLIC_KEY：");
        System.out.println(readText(PUBLIC_FILE));
        System.out.println("务必备份 " + PRIVATE_FILE + "：丢了就没法再签新密钥（已发出的仍然可用）。");
    }

    private static String issue(int id, int expiryDay, int deviceTag) throws Exception {
        byte[] priv = Base64.getDecoder().decode(readText(PRIVATE_FILE));
        PrivateKey key = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(priv));
        byte[] payload = ByteBuffer.allocate(12).putInt(id).putInt(expiryDay).putInt(deviceTag).array();
        Signature signer = Signature.getInstance(SIG_ALG);
        signer.initSign(key);
        signer.update(payload);
        byte[] sig = signer.sign();
        byte[] all = new byte[payload.length + sig.length];
        System.arraycopy(payload, 0, all, 0, payload.length);
        System.arraycopy(sig, 0, all, payload.length, sig.length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(all);
    }

    /** 设备号文本转成 4 字节：any / 0 表示不绑定；否则取 8 位十六进制（横线、空格可省略）。 */
    private static int parseDevice(String arg) {
        String hex = arg.replaceAll("[^0-9A-Fa-f]", "");
        if (arg.equalsIgnoreCase("any") || hex.isEmpty() || hex.matches("0+")) return 0;
        if (hex.length() != 8) {
            throw new IllegalArgumentException("设备号应是 8 位十六进制（如 A1B2-C3D4），收到：" + arg);
        }
        return (int) Long.parseLong(hex, 16);
    }

    /** 有效期转成「纪元日」（1970-01-01 起的天数）。null 表示永久（0）。 */
    private static int parseExpiry(String arg) {
        if (arg == null || arg.isBlank()) return 0;
        LocalDate date = arg.startsWith("+")
            ? LocalDate.now().plusDays(Long.parseLong(arg.substring(1)))
            : LocalDate.parse(arg);
        return (int) date.toEpochDay();
    }

    private static String readText(Path path) throws Exception {
        return Files.readString(path).trim();
    }

    private static void writeText(Path path, String text) throws Exception {
        Files.writeString(path, text);
    }
}
