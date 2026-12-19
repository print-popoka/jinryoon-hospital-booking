package com.example.hospitalbooking.ui;

import android.content.Context;
import android.util.AttributeSet;

import androidx.recyclerview.widget.RecyclerView;

/** The fixed 18-slot grid expands fully; the enclosing ScrollView owns scrolling. */
public final class ExpandedTimeGrid extends RecyclerView {
    public ExpandedTimeGrid(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        // An UNSPECIFIED spec can still carry the viewport height. RecyclerView uses
        // that hint to stop laying out rows, trapping a nested grid in landscape.
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }
}
