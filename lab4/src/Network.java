import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class Network {
    private final List<Node> nodes = new ArrayList<>();
    private final Random random;

    public Network(long seed) {
        this.random = new Random(seed);
    }

    public void add(Node node) {
        nodes.add(node);
    }

    public List<Node> getNodes() {
        return nodes;
    }

    public Node drawMiner(List<Node> candidates) {
        double total = candidates.stream().mapToDouble(Node::getPower).sum();
        double r = random.nextDouble() * total;
        for (Node n : candidates) {
            r -= n.getPower();
            if (r < 0) {
                return n;
            }
        }
        return candidates.get(candidates.size() - 1);
    }

    public List<String> broadcast(Node sender, Block block, List<Node> receivers) {
        List<String> log = new ArrayList<>();
        for (Node n : receivers) {
            if (n == sender) {
                continue;
            }
            boolean ok = n.receiveBlock(new Block(block));
            log.add("  " + n.getName() + ": " + (ok ? "zweryfikowany, dodany" : "odrzucony"));
        }
        return log;
    }
}
