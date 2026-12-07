package timeeval.rules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Orders rules so that every rule comes after the rules it depends on (Kahn's algorithm).
 * When several rules are ready at once, the one declared first goes first, so the order is deterministic.
 */
public final class RuleGraph {

    private RuleGraph() {
    }

    /**
     * @param dependencies rule name to the names it depends on, in declaration order
     * @return the names in evaluation order
     * @throws RuleConfigException if the rules depend on each other in a cycle
     */
    public static List<String> order(LinkedHashMap<String, Set<String>> dependencies) {
        Map<String, Integer> position = new HashMap<>();
        Map<String, Integer> waitingOn = new HashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        for (var entry : dependencies.entrySet()) {
            position.put(entry.getKey(), position.size());
            waitingOn.put(entry.getKey(), 0);
        }
        for (var entry : dependencies.entrySet()) {
            for (String dependency : entry.getValue()) {
                if (!position.containsKey(dependency)) {
                    throw new IllegalArgumentException(entry.getKey() + " depends on unknown rule " + dependency);
                }
                waitingOn.merge(entry.getKey(), 1, Integer::sum);
                dependents.computeIfAbsent(dependency, d -> new ArrayList<>()).add(entry.getKey());
            }
        }

        PriorityQueue<String> ready = new PriorityQueue<>((a, b) -> position.get(a) - position.get(b));
        waitingOn.forEach((name, count) -> {
            if (count == 0) {
                ready.add(name);
            }
        });
        List<String> order = new ArrayList<>();
        while (!ready.isEmpty()) {
            String next = ready.poll();
            order.add(next);
            for (String dependent : dependents.getOrDefault(next, List.of())) {
                if (waitingOn.merge(dependent, -1, Integer::sum) == 0) {
                    ready.add(dependent);
                }
            }
        }

        if (order.size() < dependencies.size()) {
            List<String> cycle = findCycle(dependencies, waitingOn).orElseThrow();
            throw new RuleConfigException(List.of("rules depend on each other in a cycle: " + String.join(" → ", cycle)));
        }
        return order;
    }

    /** Finds one cycle among the rules that could not be ordered, as A → B → A. */
    private static Optional<List<String>> findCycle(Map<String, Set<String>> dependencies, Map<String, Integer> waitingOn) {
        for (String start : dependencies.keySet()) {
            if (waitingOn.get(start) == 0) {
                continue;
            }
            Deque<String> path = new ArrayDeque<>();
            Optional<List<String>> cycle = walk(start, dependencies, waitingOn, path);
            if (cycle.isPresent()) {
                return cycle;
            }
        }
        return Optional.empty();
    }

    private static Optional<List<String>> walk(String node, Map<String, Set<String>> dependencies,
                                               Map<String, Integer> waitingOn, Deque<String> path) {
        if (path.contains(node)) {
            List<String> cycle = new ArrayList<>();
            boolean inCycle = false;
            for (var it = path.descendingIterator(); it.hasNext(); ) {
                String n = it.next();
                inCycle |= n.equals(node);
                if (inCycle) {
                    cycle.add(n);
                }
            }
            cycle.add(node);
            return Optional.of(cycle);
        }
        path.push(node);
        for (String dependency : dependencies.get(node)) {
            if (waitingOn.get(dependency) > 0) {
                Optional<List<String>> cycle = walk(dependency, dependencies, waitingOn, path);
                if (cycle.isPresent()) {
                    return cycle;
                }
            }
        }
        path.pop();
        return Optional.empty();
    }
}
