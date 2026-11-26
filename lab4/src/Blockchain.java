import java.util.ArrayList;
import java.util.List;

public class Blockchain {
    public static final String GENESIS_PREVIOUS_HASH = "0";
    private final int difficulty;
    private final List<Block> chain = new ArrayList<>();

    public Blockchain(int difficulty) {
        this.difficulty = difficulty;
        Block genesis = new Block("Blok pierwotny", GENESIS_PREVIOUS_HASH, 0L);
        genesis.mineBlock(difficulty);
        chain.add(genesis);
    }

    public Blockchain(Blockchain other) {
        this.difficulty = other.difficulty;
        for (Block b : other.chain) {
            chain.add(new Block(b));
        }
    }

    public int getDifficulty() {
        return difficulty;
    }

    public List<Block> getBlocks() {
        return chain;
    }

    public Block last() {
        return chain.get(chain.size() - 1);
    }

    public int size() {
        return chain.size();
    }

    public Block mineNext(String data) {
        Block block = new Block(data, last().hash);
        block.mineBlock(difficulty);
        chain.add(block);
        return block;
    }

    public boolean append(Block block) {
        if (!validBlock(block, last(), difficulty).isEmpty()) {
            return false;
        }
        chain.add(new Block(block));
        return true;
    }

    public void replaceWith(List<Block> blocks) {
        chain.clear();
        for (Block b : blocks) {
            chain.add(new Block(b));
        }
    }

    public static List<String> validBlock(Block block, Block previous, int difficulty) {
        List<String> errors = new ArrayList<>();
        if (!block.hash.equals(block.calculateHash())) {
            errors.add("niepoprawny hash");
        }
        if (!block.hash.startsWith(Util.zeros(difficulty))) {
            errors.add("hash nie spełnia trudności " + difficulty);
        }
        String expectedPrevious = previous == null ? GENESIS_PREVIOUS_HASH : previous.hash;
        if (!block.previousHash.equals(expectedPrevious)) {
            errors.add("previousHash nie zgadza się z poprzednim blokiem");
        }
        return errors;
    }

    public static List<String> verify(List<Block> blocks, int difficulty) {
        List<String> report = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Block previous = i == 0 ? null : blocks.get(i - 1);
            for (String e : validBlock(blocks.get(i), previous, difficulty)) {
                report.add("blok " + i + ": " + e);
            }
        }
        return report;
    }

    public List<String> verify() {
        return verify(chain, difficulty);
    }

    public boolean isChainValid() {
        return verify().isEmpty();
    }

    public String toJson() {
        StringBuilder b = new StringBuilder("[\n");
        for (int i = 0; i < chain.size(); i++) {
            b.append(chain.get(i).toJson("  "));
            b.append(i < chain.size() - 1 ? ",\n" : "\n");
        }
        return b.append("]").toString();
    }
}
