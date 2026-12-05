package attrium.ru.api.settings.impl;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import attrium.ru.api.settings.Setting;
import attrium.ru.api.settings.SettingType;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Dual-thumb non-overlapping range setting (------O=======O------) for ms randomization.
 * Guarantees lowValue <= highValue - minGap so the two thumbs can never overlap or cross.
 */
public class RangeSetting extends Setting<double[]> {
    private final double minLimit;
    private final double maxLimit;
    private final double step;
    private final String suffix;
    private double lowValue;
    private double highValue;

    public RangeSetting(
            String name,
            String description,
            double defaultLow,
            double defaultHigh,
            double minLimit,
            double maxLimit,
            double step,
            String suffix
    ) {
        super(name, description, new double[]{defaultLow, defaultHigh}, SettingType.NUMBER);
        this.minLimit = Math.min(minLimit, maxLimit);
        this.maxLimit = Math.max(minLimit, maxLimit);
        this.step = step <= 0.0D ? 1.0D : step;
        this.suffix = suffix == null ? "" : suffix;
        this.lowValue = this.minLimit;
        this.highValue = this.maxLimit;
        setRange(defaultLow, defaultHigh);
    }

    public RangeSetting(
            String name,
            String description,
            double defaultLow,
            double defaultHigh,
            double minLimit,
            double maxLimit,
            double step
    ) {
        this(name, description, defaultLow, defaultHigh, minLimit, maxLimit, step, "ms");
    }

    public double getMinLimit() {
        return minLimit;
    }

    public double getMaxLimit() {
        return maxLimit;
    }

    public double getStep() {
        return step;
    }

    public String getSuffix() {
        return suffix;
    }

    public double getMinGap() {
        double span = maxLimit - minLimit;
        if (span <= 0.0D) {
            return 0.0D;
        }
        return Math.min(step, span);
    }

    public double getLowValue() {
        return lowValue;
    }

    public double getHighValue() {
        return highValue;
    }

    public void setLowValue(double rawLow) {
        double snapped = snapAndClamp(rawLow);
        double maxAllowedLow = Math.max(minLimit, highValue - getMinGap());
        double clampedLow = Math.min(snapped, maxAllowedLow);
        applyRange(clampedLow, highValue);
    }

    public void setHighValue(double rawHigh) {
        double snapped = snapAndClamp(rawHigh);
        double minAllowedHigh = Math.min(maxLimit, lowValue + getMinGap());
        double clampedHigh = Math.max(snapped, minAllowedHigh);
        applyRange(lowValue, clampedHigh);
    }

    public void setRange(double rawLow, double rawHigh) {
        double a = snapAndClamp(Math.min(rawLow, rawHigh));
        double b = snapAndClamp(Math.max(rawLow, rawHigh));
        double gap = getMinGap();
        if ((b - a) < gap) {
            if (a + gap <= maxLimit) {
                b = snapAndClamp(a + gap);
            } else {
                b = maxLimit;
                a = snapAndClamp(Math.max(minLimit, b - gap));
            }
        }
        applyRange(a, b);
    }

    public long sampleRandomMs() {
        long lo = Math.max(0L, Math.round(Math.min(lowValue, highValue)));
        long hi = Math.max(lo, Math.round(Math.max(lowValue, highValue)));
        if (lo == hi) {
            return lo;
        }
        return ThreadLocalRandom.current().nextLong(lo, hi + 1L);
    }

    public double sampleRandomDouble() {
        double lo = Math.min(lowValue, highValue);
        double hi = Math.max(lowValue, highValue);
        if (hi <= lo + 1.0E-9D) {
            return lo;
        }
        return ThreadLocalRandom.current().nextDouble(lo, hi);
    }

    /**
     * Samples a realistic human-like millisecond delay from [lowValue, highValue].
     * - gaussian=true clusters around the midpoint with sigma = span / 5.0 (truncated bell curve).
     * - outlierChancePct (0-35%) occasionally adds a natural slow hesitation tail.
     */
    public long sampleHumanizedMs(boolean gaussian, double outlierChancePct) {
        return Math.max(0L, Math.round(sampleHumanizedDouble(gaussian, outlierChancePct)));
    }

    public double sampleHumanizedDouble(boolean gaussian, double outlierChancePct) {
        double lo = Math.min(lowValue, highValue);
        double hi = Math.max(lowValue, highValue);
        double span = hi - lo;
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        double sampled;
        if (span <= 1.0E-9D) {
            sampled = lo;
        } else if (gaussian) {
            double mean = (lo + hi) * 0.5D;
            double stdDev = span / 5.0D;
            double g = mean + rng.nextGaussian() * stdDev;
            sampled = Math.max(lo, Math.min(hi, g));
        } else {
            sampled = rng.nextDouble(lo, hi);
        }

        double chance = Math.max(0.0D, Math.min(100.0D, outlierChancePct));
        if (chance > 0.0D && rng.nextDouble(100.0D) < chance) {
            double tailBase = span > 10.0D ? span : Math.max(20.0D, hi * 0.25D);
            double extra = tailBase * rng.nextDouble(0.15D, 0.45D);
            double ceiling = Math.max(maxLimit, hi + extra);
            sampled = Math.min(ceiling, Math.max(hi, sampled + extra));
        }
        return Math.max(0.0D, sampled);
    }

    private double snapAndClamp(double val) {
        double safe = Double.isFinite(val) ? val : minLimit;
        double clamped = Math.max(minLimit, Math.min(maxLimit, safe));
        double snapped = Math.round(clamped / step) * step;
        return Math.max(minLimit, Math.min(maxLimit, snapped));
    }

    private void applyRange(double newLow, double newHigh) {
        if (Double.compare(newLow, this.lowValue) == 0 && Double.compare(newHigh, this.highValue) == 0) {
            return;
        }
        this.lowValue = newLow;
        this.highValue = newHigh;
        super.setValue(new double[]{newLow, newHigh});
    }

    @Override
    protected double[] normalize(double[] value) {
        if (value == null || value.length < 2) {
            return new double[]{lowValue, highValue};
        }
        double a = snapAndClamp(Math.min(value[0], value[1]));
        double b = snapAndClamp(Math.max(value[0], value[1]));
        double gap = getMinGap();
        if ((b - a) < gap) {
            if (a + gap <= maxLimit) {
                b = snapAndClamp(a + gap);
            } else {
                b = maxLimit;
                a = snapAndClamp(Math.max(minLimit, b - gap));
            }
        }
        this.lowValue = a;
        this.highValue = b;
        return new double[]{a, b};
    }

    @Override
    public JsonElement toJson() {
        JsonObject obj = new JsonObject();
        obj.addProperty("min", lowValue);
        obj.addProperty("max", highValue);
        return obj;
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element == null) {
            return;
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            double lo = obj.has("min") && obj.get("min").isJsonPrimitive() ? obj.get("min").getAsDouble() : lowValue;
            double hi = obj.has("max") && obj.get("max").isJsonPrimitive() ? obj.get("max").getAsDouble() : highValue;
            setRange(lo, hi);
        } else if (element.isJsonPrimitive()) {
            double v = element.getAsDouble();
            setRange(v, v + getMinGap());
        }
    }
}
