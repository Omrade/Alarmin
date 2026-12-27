package com.omrade.alarmin.alarms;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** A short mono PCM pattern for when both system and user alarm sounds are unavailable. */
final class AlarmFallbackWave {
    private static final int SAMPLE_RATE = 16_000;
    private static final int SAMPLE_COUNT = 19_200;
    private static final int HEADER_BYTES = 44;
    private static final int DATA_BYTES = SAMPLE_COUNT * Short.BYTES;
    static final int LENGTH = HEADER_BYTES + DATA_BYTES;

    private AlarmFallbackWave() {}

    static byte[] create() {
        ByteBuffer wave = ByteBuffer.allocate(LENGTH).order(ByteOrder.LITTLE_ENDIAN);
        wave.putInt(0x46464952).putInt(LENGTH - 8); // RIFF
        wave.putInt(0x45564157).putInt(0x20746d66).putInt(16); // WAVE, fmt
        wave.putShort((short) 1).putShort((short) 1); // PCM, mono
        wave.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * Short.BYTES).putShort((short) Short.BYTES).putShort((short) 16);
        wave.putInt(0x61746164).putInt(DATA_BYTES); // data

        int noteLength = SAMPLE_RATE * 3 / 10;
        int noteInterval = SAMPLE_RATE * 4 / 10;
        for (int sample = 0; sample < SAMPLE_COUNT; sample++) {
            int position = sample % noteInterval;
            if (position >= noteLength) {
                wave.putShort((short) 0);
                continue;
            }
            double envelope = Math.min(1, Math.min(position, noteLength - position) / (SAMPLE_RATE * 0.02));
            double frequency = sample / noteInterval == 1 ? 660 : 880;
            double angle = 2 * Math.PI * frequency * position / SAMPLE_RATE;
            wave.putShort((short) (12_000 * envelope * Math.sin(angle)));
        }
        return wave.array();
    }
}
