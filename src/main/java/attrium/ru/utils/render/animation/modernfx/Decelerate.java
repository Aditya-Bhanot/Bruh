package attrium.ru.utils.render.animation.modernfx;


public class Decelerate extends Animation {

    @Override
    public double calculation(double value) {
        double x = value / ms;
        return 1 - (x - 1) * (x - 1);
    }

    public Decelerate setMs(int ms) {
        this.ms = ms;
        return this;
    }

    public Decelerate setValue(double value) {
        this.value = value;
        return this;
    }
}
