package com.example.smartstudy.main;

import com.example.smartstudy.R;

import org.junit.Test;

import static org.junit.Assert.*;

public class MainPagerAdapterTest {
    @Test
    public void mapsAllFiveBottomNavTabsBidirectionally() {
        int[] expectedIds = {
                R.id.nav_home,
                R.id.nav_schedule,
                R.id.nav_study,
                R.id.nav_device,
                R.id.nav_statistics
        };

        assertEquals(expectedIds.length, MainPagerAdapter.TAB_COUNT);
        for (int pos = 0; pos < expectedIds.length; pos++) {
            assertEquals(pos, MainPagerAdapter.positionForMenuId(expectedIds[pos]));
            assertEquals(expectedIds[pos], MainPagerAdapter.menuIdForPosition(pos));
        }
        assertEquals(-1, MainPagerAdapter.positionForMenuId(-12345));
        assertEquals(R.id.nav_home, MainPagerAdapter.menuIdForPosition(99));
    }
}
