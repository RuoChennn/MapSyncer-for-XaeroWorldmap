package com.mapsyncer.network.payload;

import java.util.HashMap;
import java.util.Map;

/** Negotiates packet acknowledgments without changing the existing payload layouts. */
public final class SyncFlowControl {
    private static final String CAPABILITY_KEY = "mapsyncer:region_ack";
    private static final ClientMeta CAPABILITY = new ClientMeta(0, "v1");
    private static final String RESPONSE_PREFIX = "ok:region_ack:";
    public static final int MAX_CHUNKS_PER_PACKET = 16;

    private SyncFlowControl() {}

    public static SyncRequestPayload[] splitRequest(Map<String, ClientMeta> metadata, boolean syncAll,
            String dimension, boolean silent) {
        Map<String, ClientMeta> tagged = new HashMap<>(metadata);
        tagged.put(CAPABILITY_KEY, CAPABILITY);
        try {
            return SyncRequestPayload.split(tagged, syncAll, dimension, silent);
        } catch (IllegalArgumentException ignored) {
            // A request at the legacy metadata limit still needs to fit without the optional marker.
            return SyncRequestPayload.split(metadata, syncAll, dimension, silent);
        }
    }

    public static boolean supportsAcknowledgments(SyncRequestPayload request) {
        return CAPABILITY.equals(request.clientMeta().get(CAPABILITY_KEY));
    }

    public static String responseStatus(long packetId) {
        return RESPONSE_PREFIX + packetId;
    }

    public static long packetId(String status) {
        if (status == null || !status.startsWith(RESPONSE_PREFIX)) {
            return 0;
        }
        try {
            return Math.max(0, Long.parseLong(status.substring(RESPONSE_PREFIX.length())));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static SyncRequestPayload acknowledgment(long packetId) {
        return new SyncRequestPayload(Map.of(), 0, 0, false, CAPABILITY_KEY, true, packetId);
    }

    public static boolean isAcknowledgment(SyncRequestPayload request) {
        return !request.syncAll() && request.silent() && request.totalParts() == 0
                && request.clientMeta().isEmpty() && CAPABILITY_KEY.equals(request.targetDimension())
                && request.requestId() > 0;
    }
}
