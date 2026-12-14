package com.example.smartstudy.auth;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import com.example.smartstudy.core.database.DatabaseHelper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Stores optional student profile details (school/major, class/year, bio, avatar image)
 * plus daily study goal synced with smart_study.db (app_settings & user_profile) and Firestore.
 */
public final class ProfileMetadataStore {
    private static final String PREFS_NAME = "smartstudy_profile_meta";
    private static final String KEY_SCHOOL_MAJOR = "school_major";
    private static final String KEY_CLASS_YEAR = "class_year";
    private static final String KEY_BIO = "bio";
    private static final String AVATAR_FILENAME = "profile_avatar.jpg";
    public static final int DEFAULT_DAILY_GOAL_MINUTES = 120;

    public static final class Data {
        public final String schoolMajor;
        public final String classYear;
        public final String bio;
        public final int dailyGoalMinutes;
        public final String avatarPath;

        public Data(String schoolMajor, String classYear, String bio,
                    int dailyGoalMinutes, String avatarPath) {
            this.schoolMajor = schoolMajor == null ? "" : schoolMajor.trim();
            this.classYear = classYear == null ? "" : classYear.trim();
            this.bio = bio == null ? "" : bio.trim();
            this.dailyGoalMinutes = Math.max(10, Math.min(1440, dailyGoalMinutes));
            this.avatarPath = avatarPath == null ? "" : avatarPath;
        }

        // Ghép Trường/Ngành và Lớp/Năm học thành 1 dòng gọn gàng để hiển thị trên Hồ sơ.
        public String formattedAcademicLine() {
            if (!schoolMajor.isEmpty() && !classYear.isEmpty()) {
                return schoolMajor + " · " + classYear;
            }
            return !schoolMajor.isEmpty() ? schoolMajor : classYear;
        }
    }

    private ProfileMetadataStore() { }

    // Đọc thông tin hồ sơ mở rộng từ SharedPreferences, mục tiêu ngày từ SQLite và đường dẫn ảnh avatar nội bộ.
    public static Data load(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String schoolMajor = prefs.getString(KEY_SCHOOL_MAJOR, "");
        String classYear = prefs.getString(KEY_CLASS_YEAR, "");
        String bio = prefs.getString(KEY_BIO, "");
        int dailyGoal = readDailyGoalMinutes(app);
        File avatarFile = new File(app.getFilesDir(), AVATAR_FILENAME);
        String avatarPath = avatarFile.exists() ? avatarFile.getAbsolutePath() : "";
        return new Data(schoolMajor, classYear, bio, dailyGoal, avatarPath);
    }

    // Lưu trường/lớp/bio vào SharedPreferences và cập nhật mục tiêu phút học/ngày vào bảng SQLite app_settings.
    public static void save(Context context, String schoolMajor, String classYear,
                            String bio, int dailyGoalMinutes) {
        Context app = context.getApplicationContext();
        int clampedGoal = Math.max(10, Math.min(1440, dailyGoalMinutes));
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SCHOOL_MAJOR, schoolMajor == null ? "" : schoolMajor.trim())
                .putString(KEY_CLASS_YEAR, classYear == null ? "" : classYear.trim())
                .putString(KEY_BIO, bio == null ? "" : bio.trim())
                .apply();
        writeDailyGoalMinutes(app, clampedGoal);
    }

    // Đọc ảnh người dùng chọn từ thư viện, thu nhỏ <= 512px và lưu vĩnh viễn vào filesDir/profile_avatar.jpg.
    public static boolean saveAvatarFromUri(Context context, Uri sourceUri) {
        if (sourceUri == null) return false;
        Context app = context.getApplicationContext();
        try (InputStream input = app.getContentResolver().openInputStream(sourceUri)) {
            if (input == null) return false;
            Bitmap decoded = BitmapFactory.decodeStream(input);
            if (decoded == null) return false;
            int maxDim = 512;
            int w = decoded.getWidth();
            int h = decoded.getHeight();
            Bitmap scaled = decoded;
            if (w > maxDim || h > maxDim) {
                float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
                scaled = Bitmap.createScaledBitmap(
                        decoded,
                        Math.max(1, Math.round(w * ratio)),
                        Math.max(1, Math.round(h * ratio)),
                        true);
                if (scaled != decoded) decoded.recycle();
            }
            File outFile = new File(app.getFilesDir(), AVATAR_FILENAME);
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, out);
            } finally {
                scaled.recycle();
            }
            updateAvatarUriColumn(app, outFile.getAbsolutePath());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    // Xóa file ảnh đại diện cục bộ và xóa đường dẫn avatar trong SQLite.
    public static void clearAvatar(Context context) {
        Context app = context.getApplicationContext();
        File avatarFile = new File(app.getFilesDir(), AVATAR_FILENAME);
        if (avatarFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            avatarFile.delete();
        }
        updateAvatarUriColumn(app, null);
    }

    // Xóa toàn bộ thông tin hồ sơ mở rộng, ảnh đại diện và đặt lại mục tiêu ngày về mặc định (khi đăng xuất).
    public static void clearAll(Context context) {
        Context app = context.getApplicationContext();
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply();
        clearAvatar(app);
        writeDailyGoalMinutes(app, DEFAULT_DAILY_GOAL_MINUTES);
    }

    // Đóng gói thông tin hồ sơ + ảnh thumbnail Base64 thành JSONObject để đồng bộ lên Firestore.
    public static JSONObject toJson(Context context) throws JSONException {
        Data data = load(context);
        JSONObject obj = new JSONObject();
        obj.put("school_major", data.schoolMajor);
        obj.put("class_year", data.classYear);
        obj.put("bio", data.bio);
        obj.put("daily_goal_minutes", data.dailyGoalMinutes);
        obj.put("avatar_base64", encodeAvatarBase64(data.avatarPath));
        return obj;
    }

    // Khôi phục thông tin hồ sơ và ảnh đại diện từ JSON tải về từ Firestore.
    public static void fromJson(Context context, JSONObject obj) {
        if (obj == null) return;
        save(context,
                obj.optString("school_major", ""),
                obj.optString("class_year", ""),
                obj.optString("bio", ""),
                obj.optInt("daily_goal_minutes", DEFAULT_DAILY_GOAL_MINUTES));
        if (obj.has("avatar_base64")) {
            String encoded = obj.optString("avatar_base64", "");
            if (encoded.trim().isEmpty()) {
                clearAvatar(context);
            } else {
                restoreAvatarFromBase64(context, encoded);
            }
        }
    }

    // Nén ảnh đại diện thành thumbnail <= 256px (JPEG 72%) rồi mã hóa chuỗi Base64 nhỏ gọn để lưu Cloud.
    private static String encodeAvatarBase64(String avatarPath) {
        if (avatarPath == null || avatarPath.trim().isEmpty()) return "";
        try {
            Bitmap decoded = BitmapFactory.decodeFile(avatarPath);
            if (decoded == null) return "";
            int maxDim = 256;
            int w = decoded.getWidth();
            int h = decoded.getHeight();
            Bitmap scaled = decoded;
            if (w > maxDim || h > maxDim) {
                float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
                scaled = Bitmap.createScaledBitmap(
                        decoded,
                        Math.max(1, Math.round(w * ratio)),
                        Math.max(1, Math.round(h * ratio)),
                        true);
                if (scaled != decoded) decoded.recycle();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try {
                scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos);
            } finally {
                scaled.recycle();
            }
            return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    // Giải mã chuỗi Base64 từ Cloud ngược lại thành file ảnh profile_avatar.jpg trong bộ nhớ trong.
    private static void restoreAvatarFromBase64(Context context, String encoded) {
        Context app = context.getApplicationContext();
        try {
            byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
            if (bytes == null || bytes.length == 0) return;
            File outFile = new File(app.getFilesDir(), AVATAR_FILENAME);
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                out.write(bytes);
            }
            updateAvatarUriColumn(app, outFile.getAbsolutePath());
        } catch (Exception ignored) { }
    }

    private static int readDailyGoalMinutes(Context context) {
        try {
            SQLiteDatabase db = DatabaseHelper.getInstance(context).getReadableDatabase();
            try (Cursor cursor = db.query("app_settings", new String[]{"daily_goal_minutes"},
                    "id = 1", null, null, null, null)) {
                if (cursor.moveToFirst()) return cursor.getInt(0);
            }
        } catch (RuntimeException ignored) { }
        return DEFAULT_DAILY_GOAL_MINUTES;
    }

    private static void writeDailyGoalMinutes(Context context, int minutes) {
        try {
            SQLiteDatabase db = DatabaseHelper.getInstance(context).getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put("daily_goal_minutes", Math.max(1, Math.min(1440, minutes)));
            values.put("updated_at_ms", System.currentTimeMillis());
            db.update("app_settings", values, "id = 1", null);
        } catch (RuntimeException ignored) { }
    }

    private static void updateAvatarUriColumn(Context context, String path) {
        try {
            SQLiteDatabase db = DatabaseHelper.getInstance(context).getWritableDatabase();
            ContentValues values = new ContentValues();
            if (path == null) values.putNull("avatar_uri");
            else values.put("avatar_uri", path);
            values.put("updated_at_ms", System.currentTimeMillis());
            db.update("user_profile", values, "id = 1", null);
        } catch (RuntimeException ignored) { }
    }
}
