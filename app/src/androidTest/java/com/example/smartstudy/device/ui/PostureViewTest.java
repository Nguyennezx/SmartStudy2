package com.example.smartstudy.device.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PostureViewTest {
    @Test public void motionPauseKeepsTheTiltedBodyInsteadOfResettingToUpright() {
        Bitmap[] images = new Bitmap[3];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            PostureView moving = newView();
            moving.setPose(35, 0, true, true, true);
            moving.setPose(35, 0, false, true, false);
            images[0] = draw(moving);
            PostureView tiltedReference = newView();
            tiltedReference.setPose(35, 0, false, true, false);
            images[1] = draw(tiltedReference);
            PostureView upright = newView();
            upright.setPose(0, 0, false, true, false);
            images[2] = draw(upright);
        });
        try {
            assertTrue("Pausing assessment must preserve the actual angle", images[0].sameAs(images[1]));
            assertFalse("Motion is not a reason to reset to upright", images[0].sameAs(images[2]));
        } finally {
            for (Bitmap image : images) image.recycle();
        }
    }

    @Test public void disconnectClearsTheOldPoseEvenDuringAnAnimation() {
        Bitmap[] images = new Bitmap[2];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            PostureView disconnected = newView();
            disconnected.setPose(20, 10, false, true, true);
            disconnected.setPose(50, 10, true, true, true);
            disconnected.setPose(0, 0, false, false, false);
            images[0] = draw(disconnected);
            PostureView empty = newView();
            images[1] = draw(empty);
        });
        try {
            assertTrue("Disconnected data must not survive as an animated pose", images[0].sameAs(images[1]));
        } finally {
            for (Bitmap image : images) image.recycle();
        }
    }

    private static PostureView newView() {
        PostureView view = new PostureView(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), null);
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 360, 260);
        return view;
    }

    private static Bitmap draw(PostureView view) {
        Bitmap bitmap = Bitmap.createBitmap(360, 260, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }
}
