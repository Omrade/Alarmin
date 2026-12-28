import com.omrade.alarmin.clock.WorldTime;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;

public final class WorldTimeHost {
    private static void expect(boolean ok, String caseName) {
        if (!ok) throw new AssertionError(caseName);
    }

    private static void compare(String utc, String home, String away, String delta, long days) {
        long stamp = Instant.parse(utc).toEpochMilli();
        var local = WorldTime.at(stamp, home);
        var city = WorldTime.at(stamp, away);
        expect(WorldTime.difference(local, city, Locale.US).equals(delta), home + " vs " + away + " " + utc);
        expect(local.toLocalDate().plusDays(days).equals(city.toLocalDate()), "Date difference " + days);
    }

    public static void main(String[] args) {
        compare("2026-03-08T06:59:59Z", "Europe/London", "America/New_York", "−05:00", 0);
        compare("2026-03-08T07:00:00Z", "Europe/London", "America/New_York", "−04:00", 0);
        compare("2026-10-25T00:59:59Z", "Europe/London", "America/New_York", "−05:00", -1);
        compare("2026-10-25T01:00:00Z", "Europe/London", "America/New_York", "−04:00", -1);
        compare("2026-06-05T07:00:00Z", "Pacific/Honolulu", "Pacific/Kiritimati", "+24:00", 1);
        compare("2026-06-05T07:00:00Z", "America/New_York", "Pacific/Kiritimati", "+18:00", 0);
        compare("2026-06-05T10:00:00Z", "Pacific/Pago_Pago", "Pacific/Kiritimati", "+25:00", 2);
        compare("2026-06-05T19:00:00Z", "Asia/Kathmandu", "Asia/Kolkata", "−00:15", 0);
        compare("2026-06-05T19:00:00Z", "UTC", "Asia/Kathmandu", "+05:45", 1);
        expect(WorldTime.normalize("Нью-Йорк").equals(WorldTime.normalize("нью иорк")), "Cyrillic spelling");
        expect(WorldTime.normalize("sao_paulo").equals(WorldTime.normalize("São Paulo")), "Diacritic");
        for (String id : args) ZoneId.of(id.split("#")[0]);
        System.out.println("PASS WorldTime: 9 date/offset cases, 2 search cases, " + args.length + " alias zones");
    }
}
