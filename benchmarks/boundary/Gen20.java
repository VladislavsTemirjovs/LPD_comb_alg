import lv.towerdefense.bench.ScenarioGenerator;
import lv.towerdefense.bench.ScenarioGenerator.SizeClass;

import java.nio.file.Files;
import java.nio.file.Path;

/** Probe for the AUTO boundary: 20x20 maps between D1 M (16x16) and L (24x24). Parameters PROPOSED, probe only. */
public class Gen20 {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        Files.createDirectories(dir);
        SizeClass c = new SizeClass("m20", 20, 20, 3, 1, 0.08, 9, 550);
        for (int seed = 11; seed <= 15; seed++) {
            var f = ScenarioGenerator.generate(c, seed);
            Files.write(dir.resolve(f.id() + ".json"), ScenarioGenerator.bytes(f));
            System.out.println(f.id());
        }
    }
}
