import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class Main {
    private static final int TRIALS = 20;
    private static final int THREADS = Runtime.getRuntime().availableProcessors();

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        String mode = args.length > 0 ? args[0] : "demo";
        switch (mode) {
            case "demo" -> demo();
            case "zad1" -> zad1();
            case "zad2" -> zad2();
            case "zad3" -> zad3();
            default -> System.out.println("Użycie: java Main demo|zad1|zad2|zad3");
        }
    }

    private static void demo() {
        int difficulty = 5;
        Blockchain bc = new Blockchain(difficulty);
        System.out.println("Trudność: " + difficulty);
        System.out.println("Blok pierwotny: " + bc.last().hash);
        for (String data : List.of("Alice -> Bob: 5", "Bob -> Carol: 2", "Carol -> Alice: 1")) {
            System.out.println("Wydobywanie bloku " + bc.size() + "...");
            Block b = bc.mineNext(data);
            System.out.println("Blok został wydobyty: " + b.hash);
        }
        System.out.println();
        System.out.println("Łańcuch poprawny: " + bc.isChainValid());
        System.out.println();
        System.out.println("Łańcuch bloków:");
        System.out.println(bc.toJson());
    }

    private static double[] stats(double[] v) {
        double min = Double.MAX_VALUE, max = 0, sum = 0;
        for (double x : v) {
            min = Math.min(min, x);
            max = Math.max(max, x);
            sum += x;
        }
        double mean = sum / v.length, sq = 0;
        for (double x : v) {
            sq += (x - mean) * (x - mean);
        }
        return new double[]{mean, min, max, Math.sqrt(sq / (v.length - 1))};
    }

    private static void zad1() throws Exception {
        String previous = Util.sha256("poprzedni blok");
        Files.createDirectories(Path.of("results"));
        try (PrintWriter raw = new PrintWriter("results/zad1_proby.csv");
             PrintWriter sum = new PrintWriter("results/zad1.csv")) {
            raw.println("tryb,trudnosc,proba,czas_ms,nonce");
            sum.println("tryb,trudnosc,srednia_ms,min_ms,max_ms,odch_std_ms,srednie_nonce");
            System.out.println("Jeden wątek, " + TRIALS + " prób na poziom trudności");
            System.out.printf("%-9s %12s %12s %12s %12s %14s%n", "trudność", "średnia [ms]", "min [ms]", "max [ms]", "odch. std", "średnie nonce");
            for (int d = 1; d <= 6; d++) {
                measure("1 wątek", d, previous, 1, raw, sum);
            }
            System.out.println();
            System.out.println(THREADS + " wątków, " + TRIALS + " prób na poziom trudności");
            System.out.printf("%-9s %12s %12s %12s %12s %14s%n", "trudność", "średnia [ms]", "min [ms]", "max [ms]", "odch. std", "średnie nonce");
            for (int d = 4; d <= 6; d++) {
                measure(THREADS + " wątków", d, previous, THREADS, raw, sum);
            }
        }
        System.out.println();
        System.out.println("Zapisano results/zad1.csv i results/zad1_proby.csv");
    }

    private static void measure(String label, int d, String previous, int threads, PrintWriter raw, PrintWriter sum) throws InterruptedException {
        double[] times = new double[TRIALS];
        double nonces = 0;
        for (int t = 0; t < TRIALS; t++) {
            Block b = new Block("Blok testowy " + d + "/" + t, previous);
            long start = System.nanoTime();
            if (threads == 1) {
                b.mineBlock(d);
            } else {
                b.mineBlockParallel(d, threads);
            }
            times[t] = (System.nanoTime() - start) / 1e6;
            nonces += b.getNonce();
            raw.printf("%s,%d,%d,%.4f,%d%n", label, d, t + 1, times[t], b.getNonce());
        }
        double[] s = stats(times);
        System.out.printf("%-9d %12.3f %12.3f %12.3f %12.3f %14.0f%n", d, s[0], s[1], s[2], s[3], nonces / TRIALS);
        sum.printf("%s,%d,%.4f,%.4f,%.4f,%.4f,%.0f%n", label, d, s[0], s[1], s[2], s[3], nonces / TRIALS);
    }

    private static void printVerification(Blockchain bc) {
        List<String> errors = bc.verify();
        System.out.println("Weryfikacja: " + (errors.isEmpty() ? "łańcuch poprawny" : "łańcuch NIEPOPRAWNY"));
        for (String e : errors) {
            System.out.println("  " + e);
        }
    }

    private static void printChain(Blockchain bc) {
        for (int i = 0; i < bc.size(); i++) {
            Block b = bc.getBlocks().get(i);
            System.out.printf("  %d  nonce=%-8d hash=%s...  prev=%s...  dane=%s%n", i, b.getNonce(), b.hash.substring(0, 16),
                    b.previousHash.length() > 16 ? b.previousHash.substring(0, 16) : b.previousHash, b.getData());
        }
    }

    private static void zad2() {
        int difficulty = 4;
        Blockchain bc = new Blockchain(difficulty);
        for (String data : List.of("Alice -> Bob: 10", "Bob -> Carol: 4", "Carol -> Dave: 3", "Dave -> Alice: 1")) {
            bc.mineNext(data);
        }
        System.out.println("1. Łańcuch po wydobyciu pięciu bloków (trudność " + difficulty + ")");
        printChain(bc);
        printVerification(bc);

        System.out.println();
        System.out.println("2. Zmiana danych w bloku 1: \"Alice -> Bob: 10\" -> \"Alice -> Bob: 1000\"");
        Block b1 = bc.getBlocks().get(1);
        b1.setData("Alice -> Bob: 1000");
        printChain(bc);
        printVerification(bc);

        System.out.println();
        System.out.println("3. Ponowne wydobycie zmienionego bloku 1");
        b1.setNonce(0);
        b1.hash = b1.calculateHash();
        b1.mineBlock(difficulty);
        printChain(bc);
        printVerification(bc);

        System.out.println();
        System.out.println("4. Przebudowa bloków 2-4");
        long start = System.nanoTime();
        for (int i = 2; i < bc.size(); i++) {
            Block b = bc.getBlocks().get(i);
            b.previousHash = bc.getBlocks().get(i - 1).hash;
            b.setNonce(0);
            b.hash = b.calculateHash();
            b.mineBlock(difficulty);
        }
        printChain(bc);
        printVerification(bc);
        System.out.printf("Czas przebudowy trzech bloków: %.1f ms%n", (System.nanoTime() - start) / 1e6);

        System.out.println();
        System.out.println("5. Zmiana nonce w bloku 3 i previousHash w bloku 4");
        bc.getBlocks().get(3).setNonce(bc.getBlocks().get(3).getNonce() + 1);
        bc.getBlocks().get(4).previousHash = Util.sha256("inny poprzedni blok");
        printVerification(bc);
    }

    private static void zad3() {
        networkDemo();
        System.out.println();
        attackMonteCarlo();
        System.out.println();
        doubleSpend("Faza 1", 0.40, 0.35, 0.25, 1, true);
        System.out.println();
        doubleSpend("Faza 2", 0.55, 0.25, 0.20, 2, true);
        System.out.println();
        int games = 200;
        System.out.println("Seria " + games + " ataków z prawdziwym wydobywaniem bloków (A z mniejszością mocy rezygnuje przy stracie 6 bloków):");
        for (double[] ph : new double[][]{{0.40, 0.35, 0.25}, {0.55, 0.25, 0.20}}) {
            int ok = 0;
            for (int g = 0; g < games; g++) {
                if (doubleSpend("", ph[0], ph[1], ph[2], 1000 + g, false)) {
                    ok++;
                }
            }
            System.out.printf("  A=%.0f%%: udane ataki %d/%d (%.1f%%)%n", ph[0] * 100, ok, games, 100.0 * ok / games);
        }
    }

    private static void networkDemo() {
        int difficulty = 4;
        Blockchain genesis = new Blockchain(difficulty);
        Network net = new Network(42);
        Node a = new Node("Górnik A", 0.40, genesis);
        Node b = new Node("Górnik B", 0.35, genesis);
        Node c = new Node("Górnik C", 0.25, genesis);
        net.add(a);
        net.add(b);
        net.add(c);
        System.out.println("Symulacja sieci: 3 węzły, trudność " + difficulty);
        int[] won = new int[3];
        for (int round = 1; round <= 12; round++) {
            Node miner = net.drawMiner(net.getNodes());
            won[net.getNodes().indexOf(miner)]++;
            Block block = miner.mine("Blok " + round + ": transakcje rundy " + round);
            System.out.printf("Runda %2d: %s wydobył blok %s...%n", round, miner.getName(), block.hash.substring(0, 16));
            net.broadcast(miner, block, net.getNodes()).forEach(System.out::println);
        }
        System.out.println();
        for (int i = 0; i < 3; i++) {
            Node n = net.getNodes().get(i);
            System.out.printf("%s: wydobyte bloki: %d, długość łańcucha: %d, łańcuch poprawny: %s, ostatni hash: %s...%n",
                    n.getName(), won[i], n.getBlockchain().size(), n.getBlockchain().isChainValid(), n.getBlockchain().last().hash.substring(0, 16));
        }

        System.out.println();
        System.out.println("Górnik C rozsyła sfałszowany blok (dane zmienione po wydobyciu):");
        Block forged = new Block("C -> C: 1000", c.getBlockchain().last().hash);
        forged.mineBlock(difficulty);
        forged.setData("C -> C: 1000000");
        net.broadcast(c, forged, net.getNodes()).forEach(System.out::println);
        System.out.println("Górnik C rozsyła blok bez wymaganej trudności:");
        Block lazy = new Block("C -> C: 5", c.getBlockchain().last().hash);
        net.broadcast(c, lazy, net.getNodes()).forEach(System.out::println);
    }

    private static boolean race(double q, int z, Random r) {
        int honest = 0, attacker = 0;
        for (int step = 0; step < 10000; step++) {
            if (r.nextDouble() < q) {
                attacker++;
            } else {
                honest++;
            }
            if (honest >= z && attacker > honest) {
                return true;
            }
            if (honest - attacker > 60) {
                return false;
            }
        }
        return false;
    }

    private static double exact(double q, int z) {
        double p = 1 - q;
        if (q >= p) {
            return 1.0;
        }
        double result = 0, logTerm = z * Math.log(p);
        for (int k = 0; k < 5000; k++) {
            if (k > 0) {
                logTerm += Math.log(q) + Math.log((double) (k + z - 1) / k);
            }
            double reach = k > z ? 1.0 : Math.pow(q / p, z - k + 1);
            result += Math.exp(logTerm) * reach;
        }
        return result;
    }

    private static void attackMonteCarlo() {
        int trials = 100000;
        Random r = new Random(2026);
        System.out.println("Atak 51%: prawdopodobieństwo, że łańcuch atakującego wyprzedzi łańcuch uczciwy");
        System.out.println("(Monte Carlo, " + trials + " prób; z = liczba potwierdzeń, na które czeka odbiorca)");
        System.out.printf("%-34s %4s %12s %12s%n", "scenariusz", "z", "symulacja", "wzór");
        double[][] scenarios = {{0.40, 1}, {0.55, 2}, {0.35, 0}, {0.25, 0}, {0.20, 0}};
        String[] names = {"Faza 1: A=40% vs B+C=60%", "Faza 2: A=55% vs B+C=45%", "B=35% vs reszta", "C=25% vs reszta", "C=20% vs reszta"};
        for (int s = 0; s < scenarios.length; s++) {
            double q = scenarios[s][0];
            for (int z : new int[]{1, 3, 6}) {
                int ok = 0;
                for (int t = 0; t < trials; t++) {
                    if (race(q, z, r)) {
                        ok++;
                    }
                }
                System.out.printf("%-34s %4d %11.2f%% %11.2f%%%n", names[s], z, 100.0 * ok / trials, 100 * exact(q, z));
            }
        }
    }

    private static boolean doubleSpend(String phase, double pa, double pb, double pc, long seed, boolean verbose) {
        int difficulty = 3, confirmations = 3;
        Blockchain genesis = new Blockchain(difficulty);
        Network net = new Network(seed);
        Node a = new Node("Górnik A", pa, genesis);
        Node b = new Node("Górnik B", pb, genesis);
        Node c = new Node("Górnik C", pc, genesis);
        List<Node> all = List.of(a, b, c);
        List<Node> honest = List.of(b, c);
        all.forEach(net::add);
        if (verbose) System.out.printf("Podwójne wydawanie, %s: A=%.0f%%, B=%.0f%%, C=%.0f%%, sklep czeka na %d potwierdzenia%n",
                phase, pa * 100, pb * 100, pc * 100, confirmations);
        for (int i = 1; i <= 2; i++) {
            Node m = net.drawMiner(all);
            Block blk = m.mine("Blok wspólny " + i);
            net.broadcast(m, blk, all);
        }
        Block pay = b.mine("A -> Sklep: 10 BTC");
        net.broadcast(b, pay, honest);
        if (verbose) System.out.println("Sieć uczciwa: blok " + (b.getBlockchain().size() - 1) + " z transakcją \"A -> Sklep: 10 BTC\"");
        a.mine("A -> A (drugi portfel): 10 BTC");
        if (verbose) System.out.println("Górnik A: prywatny blok " + (a.getBlockchain().size() - 1) + " z transakcją \"A -> A (drugi portfel): 10 BTC\"");
        int forkHeight = a.getBlockchain().size() - 1;
        for (int round = 1; round <= 2000; round++) {
            Node m = net.drawMiner(all);
            if (m == a) {
                a.mine("Blok prywatny A, runda " + round);
            } else {
                Block blk = m.mine("Blok uczciwy, runda " + round);
                net.broadcast(m, blk, honest);
            }
            int pub = b.getBlockchain().size(), priv = a.getBlockchain().size();
            int confirmed = pub - forkHeight;
            if (verbose) System.out.printf("Runda %2d: %-8s | długość łańcucha publicznego: %2d, prywatnego A: %2d | potwierdzenia płatności: %d%n",
                    round, m.getName(), pub, priv, Math.max(0, confirmed));
            if (confirmed >= confirmations && priv > pub) {
                if (verbose) System.out.println("A publikuje dłuższy łańcuch prywatny:");
                for (Node n : honest) {
                    boolean accepted = n.receiveChain(a.getBlockchain().getBlocks());
                    if (verbose) {
                        System.out.println("  " + n.getName() + ": " + (accepted ? "łańcuch zweryfikowany i przyjęty (reguła najdłuższego łańcucha)" : "odrzucony"));
                    }
                }
                boolean paid = b.getBlockchain().getBlocks().stream().anyMatch(x -> x.getData().equals("A -> Sklep: 10 BTC"));
                if (verbose) System.out.println("Transakcja \"A -> Sklep: 10 BTC\" w łańcuchu sieci: " + (paid ? "jest" : "NIE MA (towar wydany, zapłata cofnięta)"));
                return !paid;
            }
            if (pa < 0.5 && pub - priv >= 6) {
                if (verbose) System.out.println("A rezygnuje: przewaga łańcucha uczciwego wynosi " + (pub - priv) + ". Płatność dla sklepu pozostaje w łańcuchu.");
                return false;
            }
        }
        if (verbose) System.out.println("Atak nie rozstrzygnął się w 2000 rundach.");
        return false;
    }
}
