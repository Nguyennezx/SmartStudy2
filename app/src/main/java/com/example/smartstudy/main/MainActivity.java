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
import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {

    private static final String STATE_SELECTED_TAB = "selected_navigation_tab";
    private int selectedTabId = R.id.nav_home;
    private ViewPager viewPager;
    private BottomNavigationView navigation;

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
        updateHeaderAccountStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateHeaderAccountStatus();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations() && AuthSession.isLoggedIn(this)) {
            new FirestoreCloudSync(this).uploadQuietlyIfSignedIn(false);
        }
    }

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

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_SELECTED_TAB, selectedTabId);
        super.onSaveInstanceState(outState);
    }
}
