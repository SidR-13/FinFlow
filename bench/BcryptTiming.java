import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Times BCryptPasswordEncoder.matches on a 40-character key, like the API key check. Run with java -cp CRYPTO_JAR BcryptTiming.java */
public class BcryptTiming {
    public static void main(String[] args) {
        int strength = Integer.parseInt(args[0]);
        var encoder = new BCryptPasswordEncoder(strength);
        String key = "pk_live_abcdefghijklmnopqrstuvwxyz012345";
        String hash = encoder.encode(key);
        for (int i = 0; i < 30; i++) encoder.matches(key, hash); // warm up
        int n = 200;
        long[] ns = new long[n];
        for (int i = 0; i < n; i++) {
            long t = System.nanoTime();
            encoder.matches(key, hash);
            ns[i] = System.nanoTime() - t;
        }
        java.util.Arrays.sort(ns);
        System.out.printf("strength %d: median %.2f ms, p95 %.2f ms, max %.2f ms (%d single-thread calls)%n",
                strength, ns[n / 2] / 1e6, ns[(int) (n * 0.95)] / 1e6, ns[n - 1] / 1e6, n);
    }
}
