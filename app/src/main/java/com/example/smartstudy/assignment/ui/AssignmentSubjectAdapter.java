package com.example.smartstudy.assignment.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.example.smartstudy.R;
import com.example.smartstudy.subject.data.Subject;

import java.util.List;

/** Adapter hiển thị tên môn học và học kỳ cho Spinner chọn môn ở phần bài tập. */
final class AssignmentSubjectAdapter extends ArrayAdapter<Subject> {
    AssignmentSubjectAdapter(@NonNull Context context, @NonNull List<Subject> subjects) {
        super(context, R.layout.item_schedule_subject_choice, subjects);
    }

    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        return bind(position, convertView, parent);
    }

    @Override
    public View getDropDownView(int position, View convertView, @NonNull ViewGroup parent) {
        return bind(position, convertView, parent);
    }

    private View bind(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        if (view == null) {
            view = LayoutInflater.from(getContext())
                    .inflate(R.layout.item_schedule_subject_choice, parent, false);
        }
        Subject subject = getItem(position);
        TextView nameView = view.findViewById(R.id.schedule_choice_name);
        TextView semesterView = view.findViewById(R.id.schedule_choice_semester);
        if (subject == null) {
            return view;
        }
        if (subject.isArchived()) {
            nameView.setText(getContext().getString(
                    R.string.assignment_subject_archived, subject.getName()));
        } else {
            nameView.setText(subject.getName());
        }
        if (subject.getId() <= 0) {
            semesterView.setVisibility(View.GONE);
        } else {
            semesterView.setVisibility(View.VISIBLE);
            semesterView.setText(subject.getSemesterName() == null
                    ? getContext().getString(R.string.semester_unassigned)
                    : subject.getSemesterName());
        }
        return view;
    }
}
