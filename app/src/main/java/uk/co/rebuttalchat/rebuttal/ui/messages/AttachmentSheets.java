package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;
import java.util.function.Consumer;

import uk.co.rebuttalchat.java.protocol.V1SharedUpload;
import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.connect.Profile;
import uk.co.rebuttalchat.rebuttal.connect.ProfileCache;
import uk.co.rebuttalchat.rebuttal.databinding.ItemExistingUploadRowBinding;
import uk.co.rebuttalchat.rebuttal.databinding.SheetAttachOptionsBinding;
import uk.co.rebuttalchat.rebuttal.databinding.SheetExistingUploadsBinding;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;

public final class AttachmentSheets {
    public interface AttachMenuCallbacks {
        void onTakePhoto();
        void onTakeVideo();
        void onRecordVoiceNote();
        void onOpenGallery();
        void onBrowseExistingUploads();
    }


    public static final class ExistingUploadsController {
        @Nullable
        private BottomSheetDialog dialog;
        @Nullable
        private SheetExistingUploadsBinding binding;

        public void show(
                @NonNull Context ctx,
                @Nullable Profile boundProfile,
                @NonNull List<V1SharedUpload> cachedUploads,
                @NonNull Consumer<V1SharedUpload> onSelected
        ) {
            dismiss();
            SheetExistingUploadsBinding b = SheetExistingUploadsBinding.inflate(LayoutInflater.from(ctx));
            BottomSheetDialog sheet = new BottomSheetDialog(ctx);
            sheet.setContentView(b.getRoot());
            sheet.setOnDismissListener(d -> {
                dialog = null;
                binding = null;
            });
            this.dialog = sheet;
            this.binding = b;
            sheet.show();
            populate(ctx, boundProfile, cachedUploads, onSelected);
        }

        public void populate(
                @NonNull Context ctx,
                @Nullable Profile boundProfile,
                @NonNull List<V1SharedUpload> uploads,
                @NonNull Consumer<V1SharedUpload> onSelected
        ) {
            if (dialog == null || !dialog.isShowing() || binding == null) {
                return;
            }
            binding.pbExistingUploadsLoading.setVisibility(View.GONE);
            binding.layoutExistingUploadsRows.removeAllViews();

            if (uploads.isEmpty()) {
                binding.tvExistingUploadsEmpty.setVisibility(View.VISIBLE);
                return;
            }
            binding.tvExistingUploadsEmpty.setVisibility(View.GONE);

            LayoutInflater inflater = LayoutInflater.from(ctx);
            for (V1SharedUpload u : uploads) {
                ItemExistingUploadRowBinding rowB =
                        ItemExistingUploadRowBinding.inflate(inflater, binding.layoutExistingUploadsRows, false);
                String thumbnail = u.thumbnailOrNull();
                String previewPath = (thumbnail != null && !thumbnail.isEmpty())
                        ? thumbnail
                        : u.path();
                String resolved = boundProfile != null
                        ? ProfileCache.resolveServerUrl(boundProfile, previewPath)
                        : previewPath;
                Glide.with(rowB.ivExistingUploadThumb)
                        .load(resolved)
                        .placeholder(R.drawable.bg_image_placeholder)
                        .error(R.drawable.ic_launcher_foreground)
                        .into(rowB.ivExistingUploadThumb);
                rowB.tvExistingUploadName.setText(u.fileName());
                rowB.getRoot().setOnClickListener(v -> {
                    onSelected.accept(u);
                    dismiss();
                });
                binding.layoutExistingUploadsRows.addView(rowB.getRoot());
            }
        }

        public void dismiss() {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
            dialog = null;
            binding = null;
        }
    }

    private AttachmentSheets() {}

    public static final class AttachOptionsController {
        @Nullable
        private BottomSheetDialog dialog;
        @Nullable
        private SheetAttachOptionsBinding binding;

        public void show(
                @NonNull Context ctx,
                boolean isConnected,
                @NonNull AttachMenuCallbacks callbacks
        ) {
            dismiss();
            ClientPreferences prefs = new ClientPreferences(ctx);
            SheetAttachOptionsBinding b = SheetAttachOptionsBinding.inflate(LayoutInflater.from(ctx));
            BottomSheetDialog sheet = new BottomSheetDialog(ctx);

            b.cbCompressUploads.setChecked(prefs.isCompressUploadsEnabled());
            b.cbCompressUploads.setOnCheckedChangeListener((btn, isChecked) ->
                    prefs.setCompressUploadsEnabled(isChecked));

            b.btnAttachPhoto.setOnClickListener(v -> {
                dismiss();
                callbacks.onTakePhoto();
            });

            b.btnAttachVideo.setOnClickListener(v -> {
                dismiss();
                callbacks.onTakeVideo();
            });

            b.btnAttachVoiceNote.setOnClickListener(v -> {
                dismiss();
                callbacks.onRecordVoiceNote();
            });

            b.btnAttachGallery.setOnClickListener(v -> {
                dismiss();
                callbacks.onOpenGallery();
            });

            b.btnAttachExistingUploads.setVisibility(isConnected ? View.VISIBLE : View.GONE);
            b.btnAttachExistingUploads.setOnClickListener(v -> {
                dismiss();
                callbacks.onBrowseExistingUploads();
            });

            sheet.setContentView(b.getRoot());
            sheet.setOnDismissListener(d -> {
                dialog = null;
                binding = null;
            });
            this.dialog = sheet;
            this.binding = b;
            sheet.show();
        }

        public void updateConnectionState(boolean isConnected) {
            if (dialog != null && dialog.isShowing() && binding != null) {
                binding.btnAttachExistingUploads.setVisibility(isConnected ? View.VISIBLE : View.GONE);
            }
        }

        public void dismiss() {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
            dialog = null;
            binding = null;
        }
    }
}