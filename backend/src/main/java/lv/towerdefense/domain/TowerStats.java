package lv.towerdefense.domain;

/**
 * Battle parameters of a tower type (rules catalog, {@code docs/R1_RULES_PROPOSAL.md}). Fields that do not apply to
 * the kind are {@code null}. Used by the battle simulator (SIM steps), never by the score rules.
 *
 * @param damage            damage per attack; ICE: optional instant physical damage, &gt;= 0 (SIM3c, 0 in r1-0.2)
 * @param cooldown          seconds between attacks
 * @param projectileSpeed   cells per second (ARCHER, CANNON)
 * @param splashRadius      cells (CANNON)
 * @param splashMinFraction lowest damage fraction at the splash edge, in [0, 1] (CANNON)
 * @param splashFalloff     alpha in {@code damage * max(minFraction, 1 - alpha * d / radius)} (CANNON)
 * @param chainRadius       cells around the primary target (MAGIC)
 * @param chainFactor       share of the primary damage dealt to the chained enemy, in [0, 1] (MAGIC)
 * @param slowFraction      speed reduction, in (0, 1): 0.4 means speed x 0.6 (ICE)
 * @param slowDuration      seconds (ICE)
 */
public record TowerStats(TowerKind kind, double damage, double cooldown, Double projectileSpeed, Double splashRadius,
                         Double splashMinFraction, Double splashFalloff, Double chainRadius, Double chainFactor,
                         Double slowFraction, Double slowDuration) {
}
