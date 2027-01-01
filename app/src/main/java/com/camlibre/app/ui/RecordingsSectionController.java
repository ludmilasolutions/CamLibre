package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.storage.RecordingsRepository;
import com.camlibre.app.storage.RecordingsRepository.MediaFilter;
import com.camlibre.app.storage.RecordingsRepository.MediaItem;
import com.camlibre.app.storage.RecordingsRepository.MediaSort;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.text.DateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Recordings & Captures section controller (Fase I).
 * Displays ONLY real CamLibre-created local MP4 videos and JPEG photos via MediaStore/app scope,
 * with async real thumbnails, filters, sorting, share, details, and safe scoped deletion.
 */
public class RecordingsSectionController {

    private final Activity activity;
    private final Palette palette;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CamLibre-MediaIO");
        t.setDaemon(true);
        return t;
    });

    private MediaFilter currentFilter = MediaFilter.ALL;
    private MediaSort currentSort = MediaSort.NEWEST_FIRST;
    private List<MediaItem> cachedItems = Collections.emptyList();

    private LinearLayout listContainer;
    private LinearLayout filterRow;
    private TextView txtSummary;

    public RecordingsSectionController(Activity activity, Palette palette) {
        this.activity = activity;
        this.palette = palette;
    }

    public View buildView() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        txtSummary = new TextView(activity);
        txtSummary.setTextColor(palette.textSecondary);
        txtSummary.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = ThemeManager.dp(activity, 10);
        txtSummary.setLayoutParams(slp);
        root.addView(txtSummary);

        filterRow = new LinearLayout(activity);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.bottomMargin = ThemeManager.dp(activity, 12);
        filterRow.setLayoutParams(flp);
        root.addView(filterRow);

        listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(listContainer);

        rebuildFilterChips();
        reload();
        return root;
    }

    public void reload() {
        if (listContainer == null) return;
        ioExecutor.execute(() -> {
            List<MediaItem> loaded = RecordingsRepository.loadAllLocalMedia(activity);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                cachedItems = loaded;
                renderItems();
            });
        });
    }

    public void shutdown() {
        ioExecutor.shutdownNow();
    }

    private void rebuildFilterChips() {
        if (filterRow == null) return;
        filterRow.removeAllViews();
        filterRow.addView(CamLibreComponents.createFilterChip(
                activity, palette, activity.getString(R.string.filter_all_media),
                currentFilter == MediaFilter.ALL, v -> {
                    currentFilter = MediaFilter.ALL;
                    rebuildFilterChips();
                    renderItems();
                }));
        filterRow.addView(CamLibreComponents.createFilterChip(
                activity, palette, activity.getString(R.string.filter_videos),
                currentFilter == MediaFilter.VIDEOS, v -> {
                    currentFilter = MediaFilter.VIDEOS;
                    rebuildFilterChips();
                    renderItems();
                }));
        filterRow.addView(CamLibreComponents.createFilterChip(
                activity, palette, activity.getString(R.string.filter_photos),
                currentFilter == MediaFilter.PHOTOS, v -> {
                    currentFilter = MediaFilter.PHOTOS;
                    rebuildFilterChips();
                    renderItems();
                }));
        filterRow.addView(CamLibreComponents.createFilterChip(
                activity, palette,
                currentSort == MediaSort.NEWEST_FIRST
                        ? activity.getString(R.string.sort_newest)
                        : activity.getString(R.string.sort_oldest),
                false, v -> {
                    currentSort = (currentSort == MediaSort.NEWEST_FIRST)
                            ? MediaSort.OLDEST_FIRST
                            : MediaSort.NEWEST_FIRST;
                    rebuildFilterChips();
                    renderItems();
                }));
    }

    private void renderItems() {
        listContainer.removeAllViews();
        List<MediaItem> filtered = RecordingsRepository.filterAndSort(cachedItems, currentFilter, currentSort);
        long totalBytes = RecordingsRepository.computeTotalMediaBytes(filtered);
        String countText = activity.getResources().getQuantityString(
                R.plurals.recordings_count_summary, filtered.size(), filtered.size());
        txtSummary.setText(countText + " • " + RecordingsRepository.formatBytes(totalBytes));

        if (filtered.isEmpty()) {
            listContainer.addView(CamLibreComponents.createEmptyState(
                    activity, palette, R.drawable.ic_cl_recordings,
                    activity.getString(R.string.empty_recordings_title),
                    activity.getString(R.string.empty_recordings_body),
                    null, null));
            return;
        }

        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (MediaItem item : filtered) {
            listContainer.addView(createMediaCard(item, df));
        }
    }

    private View createMediaCard(MediaItem item, DateFormat df) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(ThemeManager.rippleRounded(
                palette.surface, palette.divider, ThemeManager.dp(activity, 1),
                ThemeManager.dp(activity, 14), ThemeManager.withAlpha(palette.primary, 40)));
        int pad = ThemeManager.dp(activity, 12);
        card.setPadding(pad, pad, ThemeManager.dp(activity, 4), pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(activity, 10);
        card.setLayoutParams(lp);
        card.setOnClickListener(v -> openMediaItem(item));

        // Real thumbnail slot (84x60dp)
        ImageView thumb = new ImageView(activity);
        thumb.setLayoutParams(new LinearLayout.LayoutParams(
                ThemeManager.dp(activity, 84), ThemeManager.dp(activity, 60)));
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(ThemeManager.roundedRect(palette.elevated, 0, 0, ThemeManager.dp(activity, 8)));
        thumb.setImageResource(item.isVideo ? R.drawable.ic_cl_recordings : R.drawable.ic_cl_photo);
        thumb.setColorFilter(palette.textSecondary, PorterDuff.Mode.SRC_IN);
        thumb.setContentDescription(item.displayName);
        loadRealThumbnailAsync(item, thumb);

        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = ThemeManager.dp(activity, 12);
        info.setLayoutParams(ilp);

        TextView title = new TextView(activity);
        title.setText(item.cameraSource.isEmpty() ? item.displayName : item.cameraSource);
        title.setTextColor(palette.textPrimary);
        title.setTextSize(14.5f);
        title.setTypeface(null, Typeface.BOLD);
        info.addView(title);

        String dateStr = item.dateMillis > 0 ? df.format(new Date(item.dateMillis)) : "";
        String metaStr = (item.isVideo
                ? (activity.getString(R.string.media_type_video) + (item.durationMillis > 0 ? " • " + RecordingsRepository.formatDuration(item.durationMillis) : ""))
                : activity.getString(R.string.media_type_photo))
                + " • " + RecordingsRepository.formatBytes(item.sizeBytes);
        TextView sub1 = new TextView(activity);
        sub1.setText(metaStr);
        sub1.setTextColor(palette.primary);
        sub1.setTextSize(12f);
        info.addView(sub1);

        if (!dateStr.isEmpty()) {
            TextView sub2 = new TextView(activity);
            sub2.setText(dateStr);
            sub2.setTextColor(palette.textSecondary);
            sub2.setTextSize(11.5f);
            info.addView(sub2);
        }

        View btnShare = CamLibreComponents.createIconButton(
                activity, palette, R.drawable.ic_cl_share,
                activity.getString(R.string.media_action_share) + " " + item.displayName,
                palette.textSecondary, v -> shareMediaItem(item));

        View btnMore = CamLibreComponents.createIconButton(
                activity, palette, R.drawable.ic_cl_more,
                activity.getString(R.string.media_action_details),
                palette.textSecondary, v -> showMediaMenu(item, df));

        card.addView(thumb);
        card.addView(info);
        card.addView(btnShare);
        card.addView(btnMore);
        return card;
    }

    private void loadRealThumbnailAsync(MediaItem item, ImageView target) {
        ioExecutor.execute(() -> {
            Bitmap bmp = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !item.contentUri.isEmpty()) {
                    bmp = activity.getContentResolver().loadThumbnail(
                            Uri.parse(item.contentUri), new Size(240, 160), null);
                } else if (!item.filePath.isEmpty()) {
                    if (item.isVideo) {
                        bmp = loadVideoThumbLegacy(item.filePath);
                    } else {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inSampleSize = 4;
                        bmp = BitmapFactory.decodeFile(item.filePath, opts);
                    }
                }
            } catch (Throwable ignored) {}
            final Bitmap finalBmp = bmp;
            if (finalBmp != null) {
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    target.clearColorFilter();
                    target.setImageBitmap(finalBmp);
                });
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static Bitmap loadVideoThumbLegacy(String path) {
        return ThumbnailUtils.createVideoThumbnail(path, android.provider.MediaStore.Images.Thumbnails.MINI_KIND);
    }

    private void openMediaItem(MediaItem item) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(Uri.parse(item.contentUri), item.mimeType);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(view);
        } catch (Exception e) {
            Toast.makeText(activity, activity.getString(R.string.media_open_no_app), Toast.LENGTH_SHORT).show();
        }
    }

    private void shareMediaItem(MediaItem item) {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType(item.mimeType);
            share.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.contentUri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(share, activity.getString(R.string.media_action_share)));
        } catch (Exception e) {
            Toast.makeText(activity, activity.getString(R.string.media_open_no_app), Toast.LENGTH_SHORT).show();
        }
    }

    private void showMediaMenu(MediaItem item, DateFormat df) {
        String[] opts = {
                activity.getString(R.string.media_action_open),
                activity.getString(R.string.media_action_share),
                activity.getString(R.string.media_action_details),
                activity.getString(R.string.media_action_delete)
        };
        new AlertDialog.Builder(activity)
                .setTitle(item.displayName)
                .setItems(opts, (d, which) -> {
                    if (which == 0) openMediaItem(item);
                    else if (which == 1) shareMediaItem(item);
                    else if (which == 2) showMediaDetails(item, df);
                    else confirmDelete(item);
                })
                .show();
    }

    private void showMediaDetails(MediaItem item, DateFormat df) {
        String details = activity.getString(R.string.media_details_template,
                item.displayName,
                item.isVideo ? activity.getString(R.string.media_type_video) : activity.getString(R.string.media_type_photo),
                item.cameraSource.isEmpty() ? activity.getString(R.string.media_camera_unknown) : item.cameraSource,
                item.dateMillis > 0 ? df.format(new Date(item.dateMillis)) : "-",
                RecordingsRepository.formatBytes(item.sizeBytes),
                item.isVideo && item.durationMillis > 0
                        ? RecordingsRepository.formatDuration(item.durationMillis)
                        : activity.getString(R.string.media_duration_na));
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.media_action_details))
                .setMessage(details)
                .setPositiveButton(activity.getString(R.string.action_close), null)
                .show();
    }

    private void confirmDelete(MediaItem item) {
        CamLibreComponents.showConfirmationDialog(
                activity,
                activity.getString(R.string.confirm_delete_media_title),
                activity.getString(R.string.confirm_delete_media_msg, item.displayName),
                activity.getString(R.string.action_delete),
                () -> ioExecutor.execute(() -> {
                    boolean ok = RecordingsRepository.deleteSafely(activity, item);
                    activity.runOnUiThread(() -> {
                        Toast.makeText(activity,
                                ok ? activity.getString(R.string.media_deleted) : activity.getString(R.string.media_delete_failed),
                                Toast.LENGTH_SHORT).show();
                        if (ok) reload();
                    });
                }));
    }
}
