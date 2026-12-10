package com.example.smartstudy.auth;

import com.android.volley.NetworkResponse;
import com.android.volley.NoConnectionError;
import com.android.volley.VolleyError;

import org.junit.Test;

import static org.junit.Assert.*;

public class FirestoreCloudSyncTest {
    @Test public void buildsPerUserFirestoreBackupDocumentUrl() {
        String url = FirestoreCloudSync.documentUrl("smartstudy-8e206", "uid_123");
        assertEquals(
                "https://firestore.googleapis.com/v1/projects/smartstudy-8e206/databases/(default)/documents/users/uid_123/sync/backup",
                url);
    }

    @Test public void mapsFirestoreHttpAndNetworkErrorsToVietnamese() {
        assertTrue(FirestoreCloudSync.mapFirestoreError(new NoConnectionError()).contains("kết nối mạng"));
        assertTrue(FirestoreCloudSync.mapFirestoreError(
                new VolleyError(new NetworkResponse(403, new byte[0], false, 0L, null)))
                .contains("quyền truy cập"));
        assertTrue(FirestoreCloudSync.mapFirestoreError(
                new VolleyError(new NetworkResponse(404, new byte[0], false, 0L, null)))
                .contains("Chưa bật Cloud Firestore"));
    }
}
