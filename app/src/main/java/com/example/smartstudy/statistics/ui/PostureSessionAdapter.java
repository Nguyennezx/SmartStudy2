package com.example.smartstudy.statistics.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.smartstudy.R;
import com.example.smartstudy.statistics.data.PostureSessionRecord;
import com.example.smartstudy.statistics.data.PostureStatsCalculator;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** RecyclerView adapter displaying persisted SmartStudy-BLE posture tracking sessions. */
public final class PostureSessionAdapter extends RecyclerView.Adapter<PostureSessionAdapter.Holder> {
    private final List<PostureSessionRecord> items = new ArrayList<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM", Locale.getDefault());

    // Cập nhật danh sách phiên đo mới cho RecyclerView và thông báo vẽ lại.
    public void submitList(List<PostureSessionRecord> next) {
        items.clear();
        if (next != null) items.addAll(next);
        notifyDataSetChanged();
    }

    // Khởi tạo ViewHolder từ layout item_posture_session.xml cho mỗi dòng lịch sử.
    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_posture_session, parent, false);
        return new Holder(view);
    }

    // Gán dữ liệu 1 phiên đo (ngày Hôm nay/Hôm qua/dd/MM, khung giờ, thời lượng, số lần nhắc và huy hiệu %) lên dòng.
    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        PostureSessionRecord item = items.get(position);
        Context context = holder.itemView.getContext();

        String todayKey = LocalDate.now().toString();
        String yesterdayKey = LocalDate.now().minusDays(1).toString();
        String dayLabel;
        if (todayKey.equals(item.dayKey)) {
            dayLabel = context.getString(R.string.stats_day_today);
        } else if (yesterdayKey.equals(item.dayKey)) {
            dayLabel = context.getString(R.string.stats_day_yesterday);
        } else {
            dayLabel = dateFormat.format(new Date(item.startedAtMs));
        }

        String timeRange = timeFormat.format(new Date(item.startedAtMs))
                + " – " + timeFormat.format(new Date(item.endedAtMs));
        holder.title.setText(context.getString(R.string.stats_session_header, dayLabel, timeRange));

        String duration = PostureStatsCalculator.formatHumanDuration(item.trackedSeconds);
        holder.subtitle.setText(context.getString(
                R.string.stats_session_detail, duration, item.alertCount));

        int pct = item.stablePercent();
        holder.percentBadge.setText(pct < 0 ? "—%" : (pct + "%"));
        int bgColor;
        int textColor;
        if (pct >= 75) {
            bgColor = 0xFFEAF6F1;
            textColor = 0xFF1F7A63;
        } else if (pct >= 50) {
            bgColor = 0xFFFFF3E6;
            textColor = 0xFFC86419;
        } else {
            bgColor = 0xFFFFECEC;
            textColor = 0xFFC93232;
        }
        holder.percentBadge.setTextColor(textColor);
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(bgColor);
        badge.setCornerRadius(10f * context.getResources().getDisplayMetrics().density);
        holder.percentBadge.setBackground(badge);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView subtitle;
        final TextView percentBadge;

        Holder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.item_posture_title);
            subtitle = itemView.findViewById(R.id.item_posture_subtitle);
            percentBadge = itemView.findViewById(R.id.item_posture_percent);
        }
    }
}
