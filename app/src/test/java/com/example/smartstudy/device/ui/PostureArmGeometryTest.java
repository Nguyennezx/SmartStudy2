package com.example.smartstudy.device.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PostureArmGeometryTest {
    @Test public void armSegmentsStayConstantLengthAcrossFullTiltRange() {
        for (int angle = -30; angle <= 60; angle += 5) {
            PostureView.ArmPose pose = PostureView.computeArmPose(angle);
            float upper = (float) Math.hypot(pose.elbowX - pose.shoulderX, pose.elbowY - pose.shoulderY);
            float forearm = (float) Math.hypot(pose.handX - pose.elbowX, pose.handY - pose.elbowY);
            assertEquals("Upper arm stretched at angle=" + angle,
                    PostureView.UPPER_ARM_LENGTH, upper, 0.05f);
            assertEquals("Forearm stretched at angle=" + angle,
                    PostureView.FOREARM_LENGTH, forearm, 0.05f);
            assertTrue("Elbow should bend below shoulder-hand line at angle=" + angle,
                    pose.elbowY >= Math.min(pose.shoulderY, pose.handY));
        }
    }
}
