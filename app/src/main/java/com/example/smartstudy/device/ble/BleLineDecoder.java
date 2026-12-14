package com.example.smartstudy.device.ble;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Keeps bytes (not decoded strings) until LF, including UTF-8 split across notifications. */
public final class BleLineDecoder {
    private static final int MAX_LINE_BYTES = 8192;
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private boolean discarding;

    // Nối từng mảnh byte nhận từ BLE vào bộ đệm; khi gặp ký tự xuống dòng \n mới giải mã UTF-8 thành chuỗi hoàn chỉnh.
    public List<String> append(byte[] chunk) {
        List<String> lines = new ArrayList<>();
        for (byte value : chunk) {
            if (value == '\n') {
                if (!discarding && pending.size() > 0) {
                    try {
                        String line = StandardCharsets.UTF_8.newDecoder()
                                .onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT)
                                .decode(ByteBuffer.wrap(pending.toByteArray())).toString();
                        if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                        if (!line.trim().isEmpty()) lines.add(line);
                    } catch (CharacterCodingException ignored) {
                        // A damaged frame must not be interpreted as a posture sample.
                    }
                }
                reset();
            } else if (!discarding) {
                if (pending.size() >= MAX_LINE_BYTES) {
                    pending.reset();
                    discarding = true;
                } else {
                    pending.write(value);
                }
            }
        }
        return lines;
    }

    // Xóa sạch bộ đệm byte dang dở khi ngắt kết nối hoặc sang dòng mới.
    public void reset() {
        pending.reset();
        discarding = false;
    }
}
