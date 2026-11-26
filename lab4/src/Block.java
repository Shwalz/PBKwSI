import java.util.concurrent.atomic.AtomicBoolean;

public class Block {
    public String hash;
    public String previousHash;
    private String data;
    private final long timeStamp;
    private int nonce;

    public Block(String data, String previousHash) {
        this(data, previousHash, System.currentTimeMillis());
    }

    public Block(String data, String previousHash, long timeStamp) {
        this.data = data;
        this.previousHash = previousHash;
        this.timeStamp = timeStamp;
        this.hash = calculateHash();
    }

    public Block(Block other) {
        this.hash = other.hash;
        this.previousHash = other.previousHash;
        this.data = other.data;
        this.timeStamp = other.timeStamp;
        this.nonce = other.nonce;
    }

    public String calculateHash() {
        return calculateHash(nonce);
    }

    private String calculateHash(int candidate) {
        return Util.sha256(previousHash + timeStamp + candidate + data);
    }

    public void mineBlock(int difficulty) {
        String target = Util.zeros(difficulty);
        while (!hash.substring(0, difficulty).equals(target)) {
            nonce++;
            hash = calculateHash();
        }
    }

    public void mineBlockParallel(int difficulty, int threads) throws InterruptedException {
        String target = Util.zeros(difficulty);
        AtomicBoolean found = new AtomicBoolean(false);
        long range = (long) Integer.MAX_VALUE / threads;
        int[] result = new int[1];
        String[] resultHash = new String[1];
        Thread[] workers = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            int from = (int) (t * range);
            int to = (int) Math.min(Integer.MAX_VALUE, from + range);
            workers[t] = new Thread(() -> {
                for (int n = from; n < to && !found.get(); n++) {
                    String h = calculateHash(n);
                    if (h.startsWith(target) && found.compareAndSet(false, true)) {
                        result[0] = n;
                        resultHash[0] = h;
                    }
                }
            });
            workers[t].start();
        }
        for (Thread w : workers) {
            w.join();
        }
        nonce = result[0];
        hash = resultHash[0];
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }

    public long getTimeStamp() {
        return timeStamp;
    }

    public int getNonce() {
        return nonce;
    }

    public void setNonce(int nonce) {
        this.nonce = nonce;
    }

    public String toJson(String indent) {
        return indent + "{\n"
                + indent + "  \"hash\": " + Util.json(hash) + ",\n"
                + indent + "  \"previousHash\": " + Util.json(previousHash) + ",\n"
                + indent + "  \"data\": " + Util.json(data) + ",\n"
                + indent + "  \"timeStamp\": " + timeStamp + ",\n"
                + indent + "  \"nonce\": " + nonce + "\n"
                + indent + "}";
    }
}
