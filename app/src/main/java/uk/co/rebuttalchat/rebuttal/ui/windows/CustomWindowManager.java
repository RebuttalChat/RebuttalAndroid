package uk.co.rebuttalchat.rebuttal.ui.windows;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import uk.co.rebuttalchat.java.protocol.RoomId;
import uk.co.rebuttalchat.java.protocol.UserId;
import uk.co.rebuttalchat.java.protocol.V1SharedCustomWindow;
import uk.co.rebuttalchat.java.protocol.V1SharedRoom;
import uk.co.rebuttalchat.java.protocol.V1SharedRoomType;
import uk.co.rebuttalchat.java.protocol.V1SharedUiButton;
import uk.co.rebuttalchat.java.protocol.V1SharedUiButtonNode;
import uk.co.rebuttalchat.java.protocol.V1SharedUiButtonStyle;
import uk.co.rebuttalchat.java.protocol.V1SharedUiColor;
import uk.co.rebuttalchat.java.protocol.V1SharedUiDivider;
import uk.co.rebuttalchat.java.protocol.V1SharedUiHstack;
import uk.co.rebuttalchat.java.protocol.V1SharedUiImage;
import uk.co.rebuttalchat.java.protocol.V1SharedUiNode;
import uk.co.rebuttalchat.java.protocol.V1SharedUiNumberinput;
import uk.co.rebuttalchat.java.protocol.V1SharedUiRoomselect;
import uk.co.rebuttalchat.java.protocol.V1SharedUiSection;
import uk.co.rebuttalchat.java.protocol.V1SharedUiSelect;
import uk.co.rebuttalchat.java.protocol.V1SharedUiSelectOption;
import uk.co.rebuttalchat.java.protocol.V1SharedUiSlider;
import uk.co.rebuttalchat.java.protocol.V1SharedUiText;
import uk.co.rebuttalchat.java.protocol.V1SharedUiTextStyle;
import uk.co.rebuttalchat.java.protocol.V1SharedUiTextinput;
import uk.co.rebuttalchat.java.protocol.V1SharedUiToggle;
import uk.co.rebuttalchat.java.protocol.V1SharedUiTrigger;
import uk.co.rebuttalchat.java.protocol.V1SharedUiUserselect;
import uk.co.rebuttalchat.java.protocol.V1SharedUiVstack;
import uk.co.rebuttalchat.java.protocol.V1SharedUser;
import uk.co.rebuttalchat.rebuttal.ProfileId;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ServerEndpoint;
import uk.co.rebuttalchat.rebuttal.connect.SessionAction;
import uk.co.rebuttalchat.rebuttal.connect.SessionRepository;
import uk.co.rebuttalchat.rebuttal.connect.SessionState;

public final class CustomWindowManager {
    private final AppCompatActivity activity;
    private final SessionRepository repo;
    private final Map<String, OpenWindow> openWindows = new LinkedHashMap<>();
    @Nullable
    private WindowsChangedListener windowsChangedListener;

    public CustomWindowManager(AppCompatActivity activity) {
        this.activity = activity;
        this.repo = SessionRepository.getInstance(activity);
    }

    public void setOnWindowsChangedListener(@Nullable WindowsChangedListener listener) {
        this.windowsChangedListener = listener;
    }

    public List<WindowSummary> getWindowsForProfile(ProfileId profileId) {
        List<WindowSummary> out = new ArrayList<>();
        if (profileId == null) {
            return out;
        }
        for (OpenWindow ow : openWindows.values()) {
            if (profileId.equals(ow.profileId)) {
                out.add(new WindowSummary(ow.profileId, ow.windowId, ow.title, !ow.dialog.isShowing()));
            }
        }
        return out;
    }

    public void reopenWindow(ProfileId profileId, String windowId) {
        if (profileId == null || windowId == null) {
            return;
        }
        OpenWindow ow = openWindows.get(windowKey(profileId, windowId));
        if (ow != null && !activity.isFinishing() && !activity.isDestroyed()) {
            if (!ow.dialog.isShowing()) {
                ow.dialog.show();
            }
            notifyWindowsChanged();
        }
    }

    public void presentWindow(Profile profile, V1SharedCustomWindow win) {
        if (profile == null || win == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        String key = windowKey(profile.profileId, win.windowId());
        OpenWindow existing = openWindows.get(key);

        if (existing != null) {
            existing.title = win.title();
            existing.dialog.setTitle(win.title());
            renderWindowContents(profile, win, existing);
            if (!existing.dialog.isShowing()) {
                existing.dialog.show();
            }
            notifyWindowsChanged();
            return;
        }

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);

        ScrollView scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(scrollLp);

        LinearLayout bodySlot = new LinearLayout(activity);
        bodySlot.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        bodySlot.setPadding(pad, dp(8), pad, dp(8));
        scroll.addView(bodySlot);

        LinearLayout actionsSlot = new LinearLayout(activity);
        actionsSlot.setOrientation(LinearLayout.VERTICAL);
        actionsSlot.setPadding(pad, dp(8), pad, dp(12));

        container.addView(scroll);
        container.addView(actionsSlot);

        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(win.title())
                .setView(container)
                .create();
        dialog.setCanceledOnTouchOutside(true);

        OpenWindow ow = new OpenWindow(profile.profileId, win.windowId(), win.title(), dialog, bodySlot, actionsSlot);
        dialog.setOnDismissListener(d -> {
            if (!ow.explicitlyClosed) {
                notifyWindowsChanged();
            }
        });

        openWindows.put(key, ow);
        renderWindowContents(profile, win, ow);
        dialog.show();
        notifyWindowsChanged();
    }

    public void closeWindow(ProfileId profileId, String windowId) {
        if (profileId == null || windowId == null) {
            return;
        }
        OpenWindow ow = openWindows.remove(windowKey(profileId, windowId));
        if (ow != null) {
            ow.explicitlyClosed = true;
            if (ow.dialog.isShowing()) {
                ow.dialog.dismiss();
            }
            notifyWindowsChanged();
        }
    }

    public void dismissAll() {
        for (OpenWindow ow : new ArrayList<>(openWindows.values())) {
            ow.explicitlyClosed = true;
            if (ow.dialog.isShowing()) {
                ow.dialog.dismiss();
            }
        }
        openWindows.clear();
        notifyWindowsChanged();
    }

    private void notifyWindowsChanged() {
        if (windowsChangedListener != null) {
            windowsChangedListener.onWindowsChanged();
        }
    }

    private void populateWrappedButtonRows(LinearLayout container, List<MaterialButton> buttons) {
        int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
        int maxRowWidth = Math.max(dp(200), (int) (screenWidth * 0.84f) - dp(32));
        int gap = dp(8);
        int rowGap = dp(6);

        LinearLayout currentRow = new LinearLayout(activity);
        currentRow.setOrientation(LinearLayout.HORIZONTAL);
        currentRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        container.addView(currentRow);

        int currentRowWidth = 0;
        int itemsInRow = 0;

        for (MaterialButton btn : buttons) {
            btn.measure(
                    View.MeasureSpec.makeMeasureSpec(maxRowWidth, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            );
            int btnWidth = Math.min(btn.getMeasuredWidth(), maxRowWidth);
            int needed = itemsInRow == 0 ? btnWidth : (currentRowWidth + gap + btnWidth);

            if (itemsInRow > 0 && needed > maxRowWidth) {
                currentRow = new LinearLayout(activity);
                currentRow.setOrientation(LinearLayout.HORIZONTAL);
                currentRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams nextRowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nextRowLp.topMargin = rowGap;
                currentRow.setLayoutParams(nextRowLp);
                container.addView(currentRow);

                currentRowWidth = 0;
                itemsInRow = 0;
            }

            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (itemsInRow > 0) {
                btnLp.setMarginStart(gap);
            }
            btn.setLayoutParams(btnLp);
            currentRow.addView(btn);

            currentRowWidth += (itemsInRow == 0 ? btnWidth : (gap + btnWidth));
            itemsInRow++;
        }
    }

    private void renderWindowContents(Profile profile, V1SharedCustomWindow win, OpenWindow ow) {
        ow.bodySlot.removeAllViews();
        ow.actionsSlot.removeAllViews();

        SessionState state = repo.getSessionState(profile.profileId);
        View bodyView = buildNodeView(activity, profile, state, win.windowId(), ow, win.body(), false);
        if (bodyView != null) {
            ow.bodySlot.addView(bodyView);
        }

        List<V1SharedUiButton> actions = win.actionsOrNull();
        if (actions != null && !actions.isEmpty()) {
            ow.actionsSlot.setVisibility(View.VISIBLE);
            for (int i = 0; i < actions.size(); i++) {
                V1SharedUiButton btn = actions.get(i);
                MaterialButton mb = createStyledButton(
                        activity,
                        btn.label(),
                        btn.styleOrNull(),
                        btn.id(),
                        btn.closeWindowOrNull(),
                        profile.profileId,
                        win.windowId(),
                        ow);
                if (i > 0) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.setMarginStart(dp(8));
                    mb.setLayoutParams(lp);
                }
                ow.actionsSlot.addView(mb);
            }
        } else {
            MaterialButton closeBtn = new MaterialButton(
                    activity, null, androidx.appcompat.R.attr.borderlessButtonStyle);
            closeBtn.setText(R.string.close);
            closeBtn.setOnClickListener(v -> closeWindow(profile.profileId, win.windowId()));
            ow.actionsSlot.addView(closeBtn);
        }
    }

    @Nullable
    private View buildNodeView(
            Context ctx,
            Profile profile,
            SessionState state,
            String windowId,
            OpenWindow ow,
            @Nullable V1SharedUiNode node,
            boolean inHorizontal
    ) {
        if (node == null) {
            return null;
        }

        if (node instanceof V1SharedUiVstack vstack) {
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            Double vSpacing = vstack.spacingOrNull();
            int gap = dp(vSpacing != null ? vSpacing.floatValue() : 8f);
            List<V1SharedUiNode> children = vstack.children();
            for (int i = 0; i < children.size(); i++) {
                View child = buildNodeView(ctx, profile, state, windowId, ow, children.get(i), false);
                if (child != null) {
                    if (i > 0 && gap > 0) {
                        applyTopMargin(child, gap);
                    }
                    col.addView(child);
                }
            }
            return col;
        }

        if (node instanceof V1SharedUiHstack hstack) {
            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setFillViewport(true);
            hsv.setHorizontalScrollBarEnabled(false);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Double hSpacing = hstack.spacingOrNull();
            int gap = dp(hSpacing != null ? hSpacing.floatValue() : 8f);
            List<V1SharedUiNode> children = hstack.children();
            for (int i = 0; i < children.size(); i++) {
                View child = buildNodeView(ctx, profile, state, windowId, ow, children.get(i), true);
                if (child != null) {
                    if (i > 0 && gap > 0) {
                        applyStartMargin(child, gap);
                    }
                    row.addView(child);
                }
            }
            hsv.addView(row);
            return hsv;
        }
        if (node instanceof V1SharedUiSection section) {
            MaterialCardView card = new MaterialCardView(ctx);
            card.setCardBackgroundColor(MaterialColors.getColor(
                    ctx, com.google.android.material.R.attr.colorSurfaceContainerLow, Color.DKGRAY));
            card.setStrokeColor(MaterialColors.getColor(
                    ctx, com.google.android.material.R.attr.colorOutlineVariant, Color.GRAY));
            card.setStrokeWidth(dp(1));
            card.setRadius(dp(12));

            LinearLayout inner = new LinearLayout(ctx);
            inner.setOrientation(LinearLayout.VERTICAL);
            int p = dp(12);
            inner.setPadding(p, p, p, p);

            String title = section.titleOrNull();
            if (title != null && !title.isEmpty()) {
                TextView tvTitle = new TextView(ctx);
                tvTitle.setText(title);
                tvTitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
                tvTitle.setTypeface(tvTitle.getTypeface(), Typeface.BOLD);
                inner.addView(tvTitle);
            }
            String description = section.descriptionOrNull();
            if (description != null && !description.isEmpty()) {
                TextView tvDesc = new TextView(ctx);
                tvDesc.setText(description);
                tvDesc.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
                tvDesc.setTextColor(MaterialColors.getColor(
                        ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
                applyTopMargin(tvDesc, dp(2));
                inner.addView(tvDesc);
            }

            List<V1SharedUiNode> children = section.children();
            for (V1SharedUiNode childNode : children) {
                View child = buildNodeView(ctx, profile, state, windowId, ow, childNode, false);
                if (child != null) {
                    applyTopMargin(child, dp(8));
                    inner.addView(child);
                }
            }
            card.addView(inner);
            return card;
        }
        if (node instanceof V1SharedUiText textNode) {
            TextView tv = new TextView(ctx);
            tv.setText(textNode.content());
            tv.setTextIsSelectable(true);
            V1SharedUiTextStyle rawStyle = textNode.styleOrNull();
            V1SharedUiTextStyle style = rawStyle != null ? rawStyle : V1SharedUiTextStyle.BODY;
            switch (style) {
                case HEADING -> {
                    tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
                    tv.setTypeface(tv.getTypeface(), Typeface.BOLD);
                }
                case CAPTION -> {
                    tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
                    tv.setTextColor(MaterialColors.getColor(
                            ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
                }
                case MONOSPACE -> {
                    tv.setTypeface(Typeface.MONOSPACE);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                    tv.setBackgroundColor(MaterialColors.getColor(
                            ctx, com.google.android.material.R.attr.colorSurfaceContainerHighest, Color.DKGRAY));
                    int pad = dp(8);
                    tv.setPadding(pad, pad, pad, pad);
                }
                case ERROR -> {
                    tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
                    tv.setTextColor(MaterialColors.getColor(
                            ctx, androidx.appcompat.R.attr.colorError, Color.RED));
                }
                case BODY -> tv.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            }
            return tv;
        }
        if (node instanceof V1SharedUiImage imgNode) {
            ImageView iv = new ImageView(ctx);
            iv.setAdjustViewBounds(true);
            Integer width = imgNode.widthOrNull();
            Integer height = imgNode.heightOrNull();
            int w = width != null ? dp(width) : ViewGroup.LayoutParams.WRAP_CONTENT;
            int h = height != null ? dp(height) : ViewGroup.LayoutParams.WRAP_CONTENT;
            iv.setLayoutParams(new LinearLayout.LayoutParams(w, h));
            String resolved = resolveServerAsset(profile.authority, imgNode.url());
            Glide.with(iv).load(resolved).placeholder(R.drawable.bg_image_placeholder).into(iv);
            return iv;
        }

        if (node instanceof V1SharedUiDivider) {
            MaterialDivider div = new MaterialDivider(ctx);
            div.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return div;
        }

        if (node instanceof V1SharedUiTextinput ti) {
            TextInputLayout til = new TextInputLayout(ctx);
            String label = ti.labelOrNull();
            if (label != null) {
                til.setHint(label);
            }
            String placeholder = ti.placeholderOrNull();
            if (placeholder != null) {
                til.setPlaceholderText(placeholder);
            }
            if (!inHorizontal) {
                til.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            TextInputEditText et = new TextInputEditText(til.getContext());
            boolean multi = Boolean.TRUE.equals(ti.multilineOrNull());
            boolean secret = Boolean.TRUE.equals(ti.secretOrNull());
            if (secret) {
                et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                et.setTransformationMethod(PasswordTransformationMethod.getInstance());
            } else if (multi) {
                et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                et.setMinLines(3);
            } else {
                et.setInputType(InputType.TYPE_CLASS_TEXT);
                et.setImeOptions(EditorInfo.IME_ACTION_DONE);
            }

            String tiValue = ti.valueOrNull();
            String initial = ow.inputValues.containsKey(ti.id())
                    ? ow.inputValues.get(ti.id())
                    : (tiValue != null ? tiValue : "");
            ow.inputValues.put(ti.id(), initial);
            et.setText(initial);

            V1SharedUiTrigger rawTrigger = ti.triggerOrNull();
            V1SharedUiTrigger trigger = rawTrigger != null ? rawTrigger : V1SharedUiTrigger.CHANGE;
            et.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(Editable s) {
                    String val = s != null ? s.toString() : "";
                    ow.inputValues.put(ti.id(), val);
                    if (trigger == V1SharedUiTrigger.CHANGE) {
                        sendInputEvent(profile.profileId, windowId, ti.id(), val, ow);
                    }
                }
            });
            et.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    String val = et.getText() != null ? et.getText().toString() : "";
                    ow.inputValues.put(ti.id(), val);
                    sendInputEvent(profile.profileId, windowId, ti.id(), val, ow);
                    return true;
                }
                return false;
            });

            til.addView(et);
            return til;
        }
        if (node instanceof V1SharedUiNumberinput ni) {
            TextInputLayout til = new TextInputLayout(ctx);
            String label = ni.labelOrNull();
            if (label != null) {
                til.setHint(label);
            }
            if (!inHorizontal) {
                til.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            TextInputEditText et = new TextInputEditText(til.getContext());
            Double step = ni.stepOrNull();
            boolean hasDecimal = step != null && step % 1.0 != 0.0;
            int flags = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED;
            if (hasDecimal) {
                flags |= InputType.TYPE_NUMBER_FLAG_DECIMAL;
            }
            et.setInputType(flags);
            et.setImeOptions(EditorInfo.IME_ACTION_DONE);

            Double niValue = ni.valueOrNull();
            String initial = ow.inputValues.containsKey(ni.id())
                    ? ow.inputValues.get(ni.id())
                    : (niValue != null ? String.valueOf(niValue) : "");
            ow.inputValues.put(ni.id(), initial);
            et.setText(initial);

            V1SharedUiTrigger rawTrigger = ni.triggerOrNull();
            V1SharedUiTrigger trigger = rawTrigger != null ? rawTrigger : V1SharedUiTrigger.CHANGE;
            et.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(Editable s) {
                    String val = s != null ? s.toString().trim() : "";
                    ow.inputValues.put(ni.id(), val);
                    if (trigger == V1SharedUiTrigger.CHANGE && !val.isEmpty() && !"-".equals(val)) {
                        sendInputEvent(profile.profileId, windowId, ni.id(), val, ow);
                    }
                }
            });
            et.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    String val = et.getText() != null ? et.getText().toString().trim() : "";
                    ow.inputValues.put(ni.id(), val);
                    sendInputEvent(profile.profileId, windowId, ni.id(), val, ow);
                    return true;
                }
                return false;
            });

            til.addView(et);
            return til;
        }
        if (node instanceof V1SharedUiSlider sl) {
            LinearLayout wrap = new LinearLayout(ctx);
            wrap.setOrientation(LinearLayout.VERTICAL);

            float min = sl.min().floatValue();
            float max = sl.max().floatValue();
            if (max <= min) {
                max = min + 1f;
            }
            Double slStep = sl.stepOrNull();
            float step = (slStep != null && slStep > 0) ? slStep.floatValue() : 0f;

            float initialFloat = sl.value().floatValue();
            String savedVal = ow.inputValues.get(sl.id());
            if (savedVal != null) {
                try {
                    initialFloat = Float.parseFloat(savedVal);
                } catch (NumberFormatException ignored) {}
            }
            initialFloat = Math.max(min, Math.min(max, initialFloat));
            if (step > 0f) {
                initialFloat = min + Math.round((initialFloat - min) / step) * step;
                initialFloat = Math.max(min, Math.min(max, initialFloat));
            }
            String initialStr = formatSliderValue(initialFloat, step);
            ow.inputValues.put(sl.id(), initialStr);

            boolean showVal = Boolean.TRUE.equals(sl.showValueOrNull());
            TextView tvHeader = new TextView(ctx);
            tvHeader.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
            String slLabel = sl.labelOrNull();
            String baseLabel = slLabel != null ? slLabel : "";
            tvHeader.setText(showVal ? (baseLabel + (baseLabel.isEmpty() ? "" : ": ") + initialStr) : baseLabel);
            if (!baseLabel.isEmpty() || showVal) {
                wrap.addView(tvHeader);
            }

            Slider slider = new Slider(ctx);
            slider.setValueFrom(min);
            slider.setValueTo(max);
            if (step > 0f) {
                slider.setStepSize(step);
            }
            slider.setValue(initialFloat);

            V1SharedUiTrigger rawTrigger = sl.triggerOrNull();
            V1SharedUiTrigger trigger = rawTrigger != null ? rawTrigger : V1SharedUiTrigger.CHANGE;
            slider.addOnChangeListener((s, value, fromUser) -> {
                String formatted = formatSliderValue(value, step);
                ow.inputValues.put(sl.id(), formatted);
                if (showVal) {
                    tvHeader.setText(baseLabel.isEmpty()
                            ? formatted
                            : tvHeader.getContext().getString(R.string.slider_label_with_value, baseLabel, formatted));
                }

                if (fromUser && trigger == V1SharedUiTrigger.CHANGE) {
                    sendInputEvent(profile.profileId, windowId, sl.id(), formatted, ow);
                }
            });

            wrap.addView(slider);
            return wrap;
        }

        if (node instanceof V1SharedUiColor colorNode) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            View swatch = new View(ctx);
            int swatchSize = dp(32);
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(swatchSize, swatchSize);
            swLp.setMarginEnd(dp(10));
            swatch.setLayoutParams(swLp);

            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setStroke(dp(1), Color.GRAY);

            String initial = ow.inputValues.containsKey(colorNode.id())
                    ? ow.inputValues.get(colorNode.id())
                    : colorNode.value();
            ow.inputValues.put(colorNode.id(), initial);
            circle.setColor(parseColorSafe(initial));
            swatch.setBackground(circle);

            TextInputLayout til = new TextInputLayout(ctx);
            til.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String label = colorNode.labelOrNull();
            til.setHint(label != null ? label : "Color (#RRGGBB)");

            TextInputEditText et = new TextInputEditText(til.getContext());
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            et.setText(initial);

            V1SharedUiTrigger rawTrigger = colorNode.triggerOrNull();
            V1SharedUiTrigger trigger = rawTrigger != null ? rawTrigger : V1SharedUiTrigger.CHANGE;
            et.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(Editable s) {
                    String val = s != null ? s.toString().trim() : "";
                    ow.inputValues.put(colorNode.id(), val);
                    circle.setColor(parseColorSafe(val));
                    if (trigger == V1SharedUiTrigger.CHANGE && (val.length() == 7 || val.length() == 9)) {
                        sendInputEvent(profile.profileId, windowId, colorNode.id(), val, ow);
                    }
                }
            });

            til.addView(et);
            row.addView(swatch);
            row.addView(til);
            return row;
        }

        if (node instanceof V1SharedUiToggle toggle) {
            LinearLayout wrap = new LinearLayout(ctx);
            wrap.setOrientation(LinearLayout.VERTICAL);

            MaterialSwitch sw = new MaterialSwitch(ctx);
            sw.setText(toggle.label());
            boolean initial = ow.inputValues.containsKey(toggle.id())
                    ? Boolean.parseBoolean(ow.inputValues.get(toggle.id()))
                    : toggle.value();
            ow.inputValues.put(toggle.id(), String.valueOf(initial));
            sw.setChecked(initial);

            V1SharedUiTrigger rawTrigger = toggle.triggerOrNull();
            V1SharedUiTrigger trigger = rawTrigger != null ? rawTrigger : V1SharedUiTrigger.CHANGE;
            sw.setOnCheckedChangeListener((btn, isChecked) -> {
                String val = String.valueOf(isChecked);
                ow.inputValues.put(toggle.id(), val);
                if (trigger == V1SharedUiTrigger.CHANGE) {
                    sendInputEvent(profile.profileId, windowId, toggle.id(), val, ow);
                }
            });
            wrap.addView(sw);

            String description = toggle.descriptionOrNull();
            if (description != null && !description.isEmpty()) {
                TextView desc = new TextView(ctx);
                desc.setText(description);
                desc.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
                desc.setTextColor(MaterialColors.getColor(
                        ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
                wrap.addView(desc);
            }
            return wrap;
        }

        if (node instanceof V1SharedUiSelect sel) {
            List<String> labels = new ArrayList<>();
            List<String> values = new ArrayList<>();
            for (V1SharedUiSelectOption opt : sel.options()) {
                labels.add(opt.label());
                values.add(opt.value());
            }
            String selValue = sel.valueOrNull();
            String initial = ow.inputValues.containsKey(sel.id())
                    ? ow.inputValues.get(sel.id())
                    : (selValue != null ? selValue : "");
            return buildDropdown(
                    ctx,
                    sel.labelOrNull(),
                    labels,
                    values,
                    initial,
                    sel.id(),
                    sel.triggerOrNull(),
                    profile.profileId,
                    windowId,
                    ow
            );
        }

        if (node instanceof V1SharedUiUserselect usel) {
            List<String> labels = new ArrayList<>();
            List<String> values = new ArrayList<>();
            if (Boolean.TRUE.equals(usel.allowNoneOrNull())) {
                labels.add("None");
                values.add("");
            }
            for (V1SharedUser u : state.users) {
                labels.add(u.name());
                values.add(u.id().toString());
            }
            UserId selectedUser = usel.valueOrNull();
            String initial = ow.inputValues.containsKey(usel.id())
                    ? ow.inputValues.get(usel.id())
                    : (selectedUser != null ? selectedUser.toString() : "");
            return buildDropdown(
                    ctx,
                    usel.labelOrNull(),
                    labels,
                    values,
                    initial,
                    usel.id(),
                    usel.triggerOrNull(),
                    profile.profileId,
                    windowId,
                    ow
            );
        }

        if (node instanceof V1SharedUiRoomselect rsel) {
            List<String> labels = new ArrayList<>();
            List<String> values = new ArrayList<>();
            if (Boolean.TRUE.equals(rsel.allowNoneOrNull())) {
                labels.add("None");
                values.add("");
            }
            Object rawRoomType = rsel.roomTypeOrNull();
            String filter = rawRoomType != null ? String.valueOf(rawRoomType) : "any";
            for (V1SharedRoom r : state.rooms) {
                boolean matches = "any".equalsIgnoreCase(filter)
                        || ("text".equalsIgnoreCase(filter) && r.type() == V1SharedRoomType.TEXT)
                        || ("voice".equalsIgnoreCase(filter) && r.type() == V1SharedRoomType.VOICE);
                if (matches) {
                    labels.add("#" + r.name());
                    values.add(r.id().toString());
                }
            }
            RoomId selectedRoom = rsel.valueOrNull();
            String initial = ow.inputValues.containsKey(rsel.id())
                    ? ow.inputValues.get(rsel.id())
                    : (selectedRoom != null ? selectedRoom.toString() : "");
            return buildDropdown(
                    ctx,
                    rsel.labelOrNull(),
                    labels,
                    values,
                    initial,
                    rsel.id(),
                    rsel.triggerOrNull(),
                    profile.profileId,
                    windowId,
                    ow
            );
        }

        if (node instanceof V1SharedUiButtonNode btnNode) {
            return createStyledButton(
                    ctx,
                    btnNode.label(),
                    btnNode.styleOrNull(),
                    btnNode.id(),
                    btnNode.closeWindowOrNull(),
                    profile.profileId,
                    windowId,
                    ow
            );
        }

        return null;
    }

    private View buildDropdown(
            Context ctx,
            @Nullable String label,
            List<String> labels,
            List<String> values,
            @Nullable String initialValue,
            String inputId,
            @Nullable V1SharedUiTrigger trigger,

            ProfileId profileId,
            String windowId,
            OpenWindow ow
    ) {
        TextInputLayout til = new TextInputLayout(
                ctx, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle);
        if (label != null) {
            til.setHint(label);
        }
        til.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AutoCompleteTextView actv = new AutoCompleteTextView(til.getContext());
        actv.setInputType(InputType.TYPE_NULL);
        actv.setKeyListener(null);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(ctx, android.R.layout.simple_list_item_1, labels);
        actv.setAdapter(adapter);
        int selectedIdx = initialValue != null ? values.indexOf(initialValue) : -1;
        if (selectedIdx >= 0) {
            actv.setText(labels.get(selectedIdx), false);
            ow.inputValues.put(inputId, values.get(selectedIdx));
        } else if (!values.isEmpty()) {
            actv.setText(labels.get(0), false);
            ow.inputValues.put(inputId, values.get(0));
        } else {
            ow.inputValues.put(inputId, "");
        }
        V1SharedUiTrigger effTrigger = trigger != null ? trigger : V1SharedUiTrigger.CHANGE;
        actv.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < values.size()) {
                String chosen = values.get(position);
                ow.inputValues.put(inputId, chosen);
                if (effTrigger == V1SharedUiTrigger.CHANGE) {
                    sendInputEvent(profileId, windowId, inputId, chosen, ow);
                }
            }
        });
        til.addView(actv);
        return til;
    }
    private MaterialButton createStyledButton(
            Context ctx,
            String label,
            @Nullable V1SharedUiButtonStyle style,
            String buttonId,
            @Nullable Boolean closeWindow,
            ProfileId profileId,
            String windowId,
            OpenWindow ow
    ) {
        V1SharedUiButtonStyle eff = style != null ? style : V1SharedUiButtonStyle.DEFAULT;
        int attr = switch (eff) {
            case SUGGESTED -> com.google.android.material.R.attr.materialButtonStyle;
            case DESTRUCTIVE, DEFAULT -> com.google.android.material.R.attr.materialButtonOutlinedStyle;
        };
        MaterialButton btn = new MaterialButton(ctx, null, attr);
        btn.setText(label);
        if (eff == V1SharedUiButtonStyle.DESTRUCTIVE) {
            btn.setTextColor(MaterialColors.getColor(
                    ctx, androidx.appcompat.R.attr.colorError
                    , Color.RED));
        }
        btn.setOnClickListener(v -> {
            sendInputEvent(profileId, windowId, buttonId, "clicked", ow);
            if (Boolean.TRUE.equals(closeWindow)) {
                closeWindow(profileId, windowId);
            }
        });
        return btn;
    }
    private void sendInputEvent(ProfileId profileId, String windowId, String inputId, String value, OpenWindow ow) {
        if (profileId == null) {
            return;
        }
        Map<String, String> snapshot = new LinkedHashMap<>(ow.inputValues);
        repo.dispatch(new SessionAction.SubmitWindowInput(
                profileId,
                windowId,
                inputId,
                value,
                snapshot
        ));
    }

    private static String resolveServerAsset(String authority, String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        if (raw.startsWith("https://") || raw.startsWith("http://")) {
            return raw;
        }
        try {
            return ServerEndpoint.parse(authority).resolveHttpsAsset(raw);
        } catch (Exception e) {
            return raw;
        }
    }
    private static String formatSliderValue(float val, float step) {
        if (step <= 0f || step % 1.0f == 0f) {
            return String.valueOf(Math.round(val));
        }
        return String.valueOf(val);
    }
    private static int parseColorSafe(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Color.TRANSPARENT;
        }
        try {
            String hex = raw.startsWith("#") ? raw : ("#" + raw);
            return Color.parseColor(hex);
        } catch (IllegalArgumentException e) {
            return Color.TRANSPARENT;
        }
    }
    private static String windowKey(ProfileId profileId, String windowId) {
        return profileId + ":" + windowId;
    }
    private static void applyTopMargin(View view, int topPx) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        LinearLayout.LayoutParams llp = (lp instanceof LinearLayout.LayoutParams existing)
                ? existing
                : new LinearLayout.LayoutParams(
                lp != null ? lp.width : ViewGroup.LayoutParams.MATCH_PARENT,
                lp != null ? lp.height : ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = topPx;
        view.setLayoutParams(llp);
    }
    private static void applyStartMargin(View view, int startPx) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        LinearLayout.LayoutParams llp = (lp instanceof LinearLayout.LayoutParams existing)
                ? existing
                : new LinearLayout.LayoutParams(
                lp != null ? lp.width : ViewGroup.LayoutParams.WRAP_CONTENT,
                lp != null ? lp.height : ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.setMarginStart(startPx);
        view.setLayoutParams(llp);
    }
    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private int dp(double value) {
        return (int) Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

}