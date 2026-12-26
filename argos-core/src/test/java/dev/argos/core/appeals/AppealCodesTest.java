package dev.argos.core.appeals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.AppealCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AppealCodesTest {

    private final AppealCodes codes = new AppealCodes();
    private final UUID player = UUID.randomUUID();

    @Test
    void aCodeOpensThePageOnceForWhoeverSawIt() {
        String code = AppealCode.random();
        codes.add(player, code, Duration.ofMinutes(15));
        codes.add(UUID.randomUUID(), AppealCode.random(), Duration.ofMinutes(15));

        assertEquals(Optional.of(player), codes.redeem(code.toLowerCase().replace("-", " ")));
        assertTrue(codes.redeem(code).isEmpty(), "used up");
    }

    @Test
    void anOldCodeIsWorthNothing() {
        String code = AppealCode.random();
        codes.add(player, code, Duration.ofSeconds(-1));

        assertTrue(codes.redeem(code).isEmpty());
    }

    @Test
    void joiningAgainKeepsTheLastCodesWorking() {
        List<String> shown = new ArrayList<>();
        for (int i = 0; i < AppealCodes.PER_PLAYER + 5; i++) {
            shown.add(AppealCode.random());
            codes.add(player, shown.getLast(), Duration.ofMinutes(15).plusSeconds(i));
        }

        assertTrue(codes.redeem(shown.getFirst()).isEmpty(), "only so many are kept");
        assertEquals(Optional.of(player), codes.redeem(shown.getLast()));
        assertEquals(Optional.of(player), codes.redeem(shown.get(shown.size() - AppealCodes.PER_PLAYER)));
    }

    @Test
    void takesNothingThatIsEasyToGuess() {
        assertTrue(codes.add(player, "1234", Duration.ofMinutes(15)).isEmpty());
        assertTrue(codes.redeem("1234").isEmpty());
        assertTrue(codes.redeem(null).isEmpty());
    }
}
