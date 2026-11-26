import java.util.List;

public class Node {
    private final String name;
    private double power;
    private final Blockchain blockchain;

    public Node(String name, double power, Blockchain genesis) {
        this.name = name;
        this.power = power;
        this.blockchain = new Blockchain(genesis);
    }

    public String getName() {
        return name;
    }

    public double getPower() {
        return power;
    }

    public void setPower(double power) {
        this.power = power;
    }

    public Blockchain getBlockchain() {
        return blockchain;
    }

    public Block mine(String data) {
        return blockchain.mineNext(data);
    }

    public boolean receiveBlock(Block block) {
        return blockchain.append(block);
    }

    public boolean receiveChain(List<Block> candidate) {
        if (candidate.size() <= blockchain.size()) {
            return false;
        }
        if (!Blockchain.verify(candidate, blockchain.getDifficulty()).isEmpty()) {
            return false;
        }
        if (!candidate.get(0).hash.equals(blockchain.getBlocks().get(0).hash)) {
            return false;
        }
        blockchain.replaceWith(candidate);
        return true;
    }
}
