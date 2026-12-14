package com.example.smartstudy.main;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewpager.widget.ViewPager;

import com.example.smartstudy.R;
import com.example.smartstudy.auth.AuthSession;
import com.example.smartstudy.auth.FirestoreCloudSync;
import com.example.smartstudy.auth.ProfileActivity;
import com.example.smartstudy.device.ble.BleSession;
import com.example.smartstudy.device.ble.SmartStudyBleClient;
import com.example.smartstudy.notifications.NotificationInbox;
import com.example.smartstudy.notifications.NotificationInboxActivity;
import com.example.smartstudy.schedule.ScheduleFragment;
import com.example.smartstudy.study.StudyFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_INBOX_KIND = "inbox_kind";
    public static final String EXTRA_INBOX_TARGET = "inbox_target";
    public static final String EXTRA_INBOX_TARGET_AT = "inbox_target_at";
    private static final String STATE_SELECTED_TAB = "selected_navigation_tab";
    private int selectedTabId = R.id.nav_home;
    private ViewPager viewPager;
    private BottomNavigationView navigation;

    // Khởi tạo màn hình chính: thiết lập ViewPager 5 tab, đồng bộ 2 chiều với BottomNavigationView và nút Hồ sơ.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        if (savedInstanceState != null) {
            selectedTabId = savedInstanceState.getInt(STATE_SELECTED_TAB, R.id.nav_home);
        }

        viewPager = findViewById(R.id.view_pager);
        navigation = findViewById(R.id.bottom_navigation);
        // Root đã chừa chỗ cho system bars, không cộng lại inset vào thanh tab.
        ViewCompat.setOnApplyWindowInsetsListener(navigation, (view, insets) -> insets);

        MainPagerAdapter pagerAdapter = new MainPagerAdapter(getSupportFragmentManager());
        viewPager.setAdapter(pagerAdapter);
        viewPager.setOffscreenPageLimit(MainPagerAdapter.TAB_COUNT - 1);

        int initialPosition = MainPagerAdapter.positionForMenuId(selectedTabId);
        if (initialPosition < 0) {
            initialPosition = MainPagerAdapter.TAB_HOME;
            selectedTabId = R.id.nav_home;
        }
        viewPager.setCurrentItem(initialPosition, false);

        viewPager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override
            public void onPageSelected(int position) {
                int menuId = MainPagerAdapter.menuIdForPosition(position);
                selectedTabId = menuId;
                if (navigation.getSelectedItemId() != menuId) {
                    navigation.setSelectedItemId(menuId);
                }
            }
        });

        navigation.setOnItemSelectedListener(item -> {
            int position = MainPagerAdapter.positionForMenuId(item.getItemId());
            if (position < 0) return false;
            selectedTabId = item.getItemId();
            if (viewPager.getCurrentItem() != position) {
                viewPager.setCurrentItem(position, true);
            }
            return true;
        });
        navigation.setOnItemReselectedListener(item -> {
            // Keep the current screen when its tab is tapped again.
        });
        navigation.setSelectedItemId(selectedTabId);

        View profileButton = findViewById(R.id.button_profile);
        if (profileButton != null) {
            profileButton.setOnClickListener(v ->
                    startActivity(new Intent(this, ProfileActivity.class)));
        }
        findViewById(R.id.button_notifications).setOnClickListener(v ->
                startActivity(new Intent(this, NotificationInboxActivity.class)));
        NotificationInbox.changes().observe(this, change -> updateNotificationDot());
        if (savedInstanceState == null) openInboxDestination(getIntent());
        updateHeaderAccountStatus();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openInboxDestination(intent);
    }

    private void openInboxDestination(Intent intent) {
        String kind = intent.getStringExtra(EXTRA_INBOX_KIND);
        if (NotificationInbox.Kind.LESSON.name().equals(kind)) {
            Bundle request = new Bundle();
            request.putLong(ScheduleFragment.REQUEST_OCCURRENCE_ID, intent.getLongExtra(EXTRA_INBOX_TARGET, 0));
            request.putLong(ScheduleFragment.REQUEST_OCCURRENCE_AT, intent.getLongExtra(EXTRA_INBOX_TARGET_AT, 0));
            getSupportFragmentManager().setFragmentResult(ScheduleFragment.REQUEST_OPEN_DAY, request);
            navigation.setSelectedItemId(R.id.nav_schedule);
        } else if (NotificationInbox.Kind.POMODORO.name().equals(kind)) {
            getSupportFragmentManager().setFragmentResult(StudyFragment.REQUEST_OPEN_SESSIONS, new Bundle());
            navigation.setSelectedItemId(R.id.nav_study);
        }
        intent.removeExtra(EXTRA_INBOX_KIND);
    }

    private void updateNotificationDot() {
        String owner = NotificationInbox.owner(this);
        NotificationInbox.runInBackground(() -> {
            boolean unread;
            try {
                unread = NotificationInbox.hasUnread(this, owner);
            } catch (RuntimeException error) {
                unread = false;
            }
            int visibility = unread ? View.VISIBLE : View.GONE;
            runOnUiThread(() -> {
                if (!isDestroyed() && NotificationInbox.isCurrentOwner(this, owner)) {
                    findViewById(R.id.notification_dot).setVisibility(visibility);
                }
            });
        });
    }

    // Cập nhật lời chào tài khoản và tự động đồng bộ Cloud khi quay lại màn hình chính.
    @Override
    protected void onResume() {
        super.onResume();
        updateHeaderAccountStatus();
        updateNotificationDot();
        if (AuthSession.isLoggedIn(this)) {
            new FirestoreCloudSync(this).syncIfDirty(null);
        }
    }

    // Lưu checkpoint BLE (nếu đang kết nối) và tự động đồng bộ Cloud khi rời khỏi app.
    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) {
            SmartStudyBleClient ble = BleSession.peek();
            if (ble != null) {
                ble.flushSessionCheckpoint();
            }
            if (AuthSession.isLoggedIn(this)) {
                new FirestoreCloudSync(this).syncIfDirty(null);
            }
        }
    }

    // Hiển thị lời chào "Xin chào, <tên>" trên thanh tiêu đề nếu đã đăng nhập, ngược lại hiện slogan mặc định.
    private void updateHeaderAccountStatus() {
        TextView subtitle = findViewById(R.id.header_subtitle);
        if (subtitle == null) return;
        AuthSession.User user = AuthSession.getCurrentUser(this);
        if (user != null) {
            subtitle.setText(getString(R.string.header_signed_in_greeting, user.effectiveName()));
        } else {
            subtitle.setText(R.string.header_subtitle);
        }
    }

    // Lưu lại tab đang chọn để khôi phục đúng vị trí khi xoay màn hình.
    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_SELECTED_TAB, selectedTabId);
        super.onSaveInstanceState(outState);
    }
}
