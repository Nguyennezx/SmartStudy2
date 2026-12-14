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
        assertEquals(
                "projects/smartstudy-8e206/databases/(default)/documents/users/uid_123/sync/backup",
                FirestoreCloudSync.documentResourceName("smartstudy-8e206", "uid_123"));
        assertEquals(
                "https://firestore.googleapis.com/v1/projects/smartstudy-8e206/databases/(default)/documents:commit",
                FirestoreCloudSync.commitUrl("smartstudy-8e206"));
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

    @Test public void detectsDirtySnapshotsAndSkipsUnchangedData() {
        String h1 = LocalDataSnapshot.sha256Hex("{\"subjects\":[{\"name\":\"Toan\"}]}");
        String h1Same = LocalDataSnapshot.sha256Hex("{\"subjects\":[{\"name\":\"Toan\"}]}");
        String h2 = LocalDataSnapshot.sha256Hex("{\"subjects\":[{\"name\":\"Ly\"}]}");

        assertEquals(h1, h1Same);
        assertNotEquals(h1, h2);

        // Same user, same hash -> skip redundant upload
        assertFalse(FirestoreCloudSync.shouldUploadForHash("uid_1", "uid_1", h1, h1Same));
        // Same user, changed data -> upload immediately
        assertTrue(FirestoreCloudSync.shouldUploadForHash("uid_1", "uid_1", h2, h1));
        // Different user -> always upload
        assertTrue(FirestoreCloudSync.shouldUploadForHash("uid_2", "uid_1", h1, h1));
        // First sync (empty last hash) -> upload
        assertTrue(FirestoreCloudSync.shouldUploadForHash("uid_1", "", h1, ""));
        // Signed out -> never upload
        assertFalse(FirestoreCloudSync.shouldUploadForHash("", "uid_1", h1, ""));
    }
}
