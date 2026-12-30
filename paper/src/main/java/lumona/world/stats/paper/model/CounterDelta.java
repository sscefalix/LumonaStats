package lumona.world.stats.paper.model;

/**
 * Накопленная дельта игровых счётчиков за период между flush.
 */
public record CounterDelta(
    long blocksMined,
    long blocksPlaced,
    long deaths,
    long playerKills,
    long mobKills,
    long distanceCm,
    long advancements
) {

    public static final CounterDelta ZERO = new CounterDelta(0L, 0L, 0L, 0L, 0L, 0L, 0L);

    /**
     * @return {@code true}, если все счётчики нулевые
     */
    public boolean isEmpty() {
        return blocksMined == 0L
            && blocksPlaced == 0L
            && deaths == 0L
            && playerKills == 0L
            && mobKills == 0L
            && distanceCm == 0L
            && advancements == 0L;
    }

    /**
     * @return новая дельта с заменённым значением достижений
     */
    public CounterDelta withAdvancements(final long value) {
        return new CounterDelta(blocksMined, blocksPlaced, deaths, playerKills, mobKills, distanceCm, value);
    }

    /**
     * @return сумма дельт
     */
    public CounterDelta plus(final CounterDelta other) {
        if (other == null) {
            return this;
        }
        return new CounterDelta(
            blocksMined + other.blocksMined,
            blocksPlaced + other.blocksPlaced,
            deaths + other.deaths,
            playerKills + other.playerKills,
            mobKills + other.mobKills,
            distanceCm + other.distanceCm,
            advancements + other.advancements
        );
    }
}
