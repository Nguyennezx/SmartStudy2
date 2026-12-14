package com.example.smartstudy.main;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentStatePagerAdapter;

import com.example.smartstudy.R;
import com.example.smartstudy.device.DeviceFragment;
import com.example.smartstudy.home.HomeFragment;
import com.example.smartstudy.schedule.ScheduleFragment;
import com.example.smartstudy.statistics.StatisticsFragment;
import com.example.smartstudy.study.StudyFragment;

/**
 * ViewPager adapter for the 5 bottom-navigation tabs, enabling horizontal swipe
 * alongside BottomNavigationView selection while keeping only the active tab RESUMED.
 */
@SuppressWarnings("deprecation")
public class MainPagerAdapter extends FragmentStatePagerAdapter {

    public static final int TAB_HOME = 0;
    public static final int TAB_SCHEDULE = 1;
    public static final int TAB_STUDY = 2;
    public static final int TAB_DEVICE = 3;
    public static final int TAB_STATISTICS = 4;
    public static final int TAB_COUNT = 5;

    // Khởi tạo adapter với chế độ chỉ giữ trạng thái RESUMED cho tab đang hiển thị.
    public MainPagerAdapter(@NonNull FragmentManager fm) {
        super(fm, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT);
    }

    // Trả về Fragment tương ứng với vị trí trang (0..4) khi người dùng vuốt hoặc chọn tab.
    @NonNull
    @Override
    public Fragment getItem(int position) {
        switch (position) {
            case TAB_SCHEDULE:
                return new ScheduleFragment();
            case TAB_STUDY:
                return new StudyFragment();
            case TAB_DEVICE:
                return new DeviceFragment();
            case TAB_STATISTICS:
                return new StatisticsFragment();
            case TAB_HOME:
            default:
                return new HomeFragment();
        }
    }

    // Tổng số tab chính của ViewPager (5 tab).
    @Override
    public int getCount() {
        return TAB_COUNT;
    }

    // Đổi từ ID nút trên BottomNavigationView sang chỉ số trang (0..4) của ViewPager.
    public static int positionForMenuId(int menuId) {
        if (menuId == R.id.nav_home) return TAB_HOME;
        if (menuId == R.id.nav_schedule) return TAB_SCHEDULE;
        if (menuId == R.id.nav_study) return TAB_STUDY;
        if (menuId == R.id.nav_device) return TAB_DEVICE;
        if (menuId == R.id.nav_statistics) return TAB_STATISTICS;
        return -1;
    }

    // Đổi ngược từ chỉ số trang ViewPager (0..4) sang ID nút trên BottomNavigationView.
    public static int menuIdForPosition(int position) {
        switch (position) {
            case TAB_SCHEDULE:
                return R.id.nav_schedule;
            case TAB_STUDY:
                return R.id.nav_study;
            case TAB_DEVICE:
                return R.id.nav_device;
            case TAB_STATISTICS:
                return R.id.nav_statistics;
            case TAB_HOME:
            default:
                return R.id.nav_home;
        }
    }
}
