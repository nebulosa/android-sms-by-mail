package io.nebulosa.smsbymail.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The SMS that Android holds until the phone is unlocked, put together from the rows in which it
 * keeps them: one for each part, as they came from the network.
 */
public final class Waiting {
    /** In the column of the port: there is none, so it is an SMS for a person. */
    private static final int NO_PORT = 1 << 16;
    /** And: it came in the format of the CDMA networks. */
    private static final int CDMA = 1 << 18;

    /** One row. */
    public static final class Part {
        public final int subId;
        final String address;
        final int reference;
        final int count;
        final int sequence;
        final int port;
        public final byte[] pdu;

        public Part(int subId, String address, int reference, int count, int sequence, int port,
                byte[] pdu) {
            this.subId = subId;
            this.address = address == null ? "" : address;
            this.reference = reference;
            this.count = count;
            this.sequence = sequence;
            this.port = port;
            this.pdu = pdu;
        }

        /** As Android calls it. */
        public String format() {
            return (port & CDMA) != 0 ? "3gpp2" : "3gpp";
        }
    }

    private Waiting() {}

    /** The complete ones, their parts in order. What is not for a person is left out. */
    public static List<List<Part>> whole(List<Part> rows) {
        List<List<Part>> out = new ArrayList<>();
        Map<String, TreeMap<Integer, Part>> open = new LinkedHashMap<>();
        for (Part p : rows) {
            if ((p.port & NO_PORT) == 0) {
                continue;
            }
            if (p.count <= 1) {
                out.add(List.of(p));
                continue;
            }
            String key = p.subId + "|" + p.reference + "|" + p.count + "|" + p.address;
            TreeMap<Integer, Part> parts = open.computeIfAbsent(key, k -> new TreeMap<>());
            parts.put(p.sequence, p);
            if (parts.size() == p.count) {
                out.add(new ArrayList<>(parts.values()));
                open.remove(key);
            }
        }
        return out;
    }

    /** The same name the message has when Android announces it. */
    public static String id(int subId, List<Part> parts) {
        List<byte[]> pdus = new ArrayList<>();
        for (Part p : parts) {
            pdus.add(p.pdu);
        }
        return Format.id(subId, pdus);
    }

    public static byte[] bytes(String hex) {
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }
}
