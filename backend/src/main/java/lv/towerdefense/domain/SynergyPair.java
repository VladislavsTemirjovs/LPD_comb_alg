package lv.towerdefense.domain;

/**
 * One positive S8 pair (B8b): option ids {@code a}, {@code b} and their pair value {@code s8Ppm} (> 0). The list of
 * these, best first, is the candidate source of {@code SynergyMove} (decision B8-4).
 */
public record SynergyPair(String a, String b, int s8Ppm) {
}
