import com.tabgrinder.brucetrigger.*;

public class InteractionTest {
  static int n;

  static void ok(boolean b, String label) {
    n++;
    if (!b) throw new AssertionError(label);
  }

  public static void main(String[] args) {
    RotaryGesture g = new RotaryGesture();
    g.begin(170);
    ok(g.move(-170) == 1, "clockwise crossing180");
    g.cancel();
    ok(g.move(-150) == 0, "cancel suppresses continuation");
    g.begin(-170);
    ok(g.move(170) == -1, "counterclockwise crossing180");
    g.begin(0);
    ok(g.move(5) == 0, "jitter below detent");
    ok(g.move(10) == 0, "accumulate below detent");
    ok(g.move(15) == 1, "one full detent");
    ok(g.move(15) == 0, "stationary no extra input");
    g.begin(0);
    ok(g.move(180) == 0, "unrealistic angular jump rejected");
    g.begin(Double.NaN);
    ok(g.move(20) == 0, "invalid gesture origin");
    g.begin(0);
    ok(g.move(Double.NaN) == 0, "invalid movement safe");
    g.begin(0);
    ok(g.move(60) == 4, "batched motion retains angular detents");
    ok(g.move(60) == 0, "no queued catchup");
    System.out.println("PASS " + n + " rotary input regression assertions.");
  }
}
