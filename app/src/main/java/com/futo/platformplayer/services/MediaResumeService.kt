package com.futo.platformplayer.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.media.MediaBrowserServiceCompat
import com.futo.platformplayer.R
import com.futo.platformplayer.activities.MainActivity
import com.futo.platformplayer.api.media.models.video.IPlatformVideo

//Lets the system media controls play the last item again after the app process is gone (media resumption).
class MediaResumeService : MediaBrowserServiceCompat() {
    private var _mediaSession: MediaSessionCompat? = null;

    override fun onCreate() {
        super.onCreate();
        val session = MediaSessionCompat(this, "PlayerResume");
        session.setPlaybackState(getPausedState());
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() {
                Log.i(TAG, "Media resume onPlay()");
                playLastItem();
            }
        });
        sessionToken = session.sessionToken;
        _mediaSession = session;
    }

    override fun onDestroy() {
        _mediaSession?.release();
        _mediaSession = null;
        super.onDestroy();
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        if (rootHints?.getBoolean(BrowserRoot.EXTRA_RECENT) != true || !isAllowedCaller(clientPackageName, clientUid))
            return null;
        return BrowserRoot(RECENT_ROOT_ID, Bundle().apply { putBoolean(BrowserRoot.EXTRA_RECENT, true) });
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        val prefs = getPrefs(this);
        val url = prefs.getString(KEY_URL, null);
        if (parentId != RECENT_ROOT_ID || url == null) {
            result.sendResult(mutableListOf());
            return;
        }

        val description = MediaDescriptionCompat.Builder()
            .setMediaId(url)
            .setTitle(prefs.getString(KEY_TITLE, null))
            .setSubtitle(prefs.getString(KEY_AUTHOR, null))
            .build();
        result.sendResult(mutableListOf(MediaBrowserCompat.MediaItem(description, MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)));
    }

    private fun isAllowedCaller(clientPackageName: String, clientUid: Int): Boolean {
        return clientUid == Process.myUid() || clientUid == Process.SYSTEM_UID ||
                packageManager.checkPermission(Manifest.permission.MEDIA_CONTENT_CONTROL, clientPackageName) == PackageManager.PERMISSION_GRANTED;
    }

    //Android blocks activity starts from the background, so the user opens the last item from a notification.
    private fun playLastItem() {
        val prefs = getPrefs(this);
        val url = prefs.getString(KEY_URL, null) ?: return;
        val intent = MainActivity.getVideoIntent(this, url, getLastPosition(this) / 1000)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager;
        notificationManager.createNotificationChannel(NotificationChannel(NOTIF_CHANNEL_ID, NOTIF_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(false);
            setSound(null, null);
        });
        val notification = NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play_white_nopad)
            .setContentTitle(prefs.getString(KEY_TITLE, null))
            .setContentText(getString(R.string.tap_to_continue_playing))
            .setContentIntent(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build();
        try {
            notificationManager.notify(NOTIF_ID, notification);
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to show resume notification", e);
        }

        //Nothing plays until the user taps the notification, so keep the play button
        _mediaSession?.setPlaybackState(getPausedState());
    }

    private fun getPausedState(): PlaybackStateCompat = PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_PREPARE)
        .setState(PlaybackStateCompat.STATE_PAUSED, getLastPosition(this), 1f)
        .build();

    companion object {
        private const val TAG = "MediaResumeService";
        private const val RECENT_ROOT_ID = "recent";
        private const val NOTIF_ID = 3;
        private const val NOTIF_CHANNEL_ID = "mediaChannel";
        private const val NOTIF_CHANNEL_NAME = "Player";
        private const val PREFS_NAME = "media_resume";
        private const val KEY_URL = "url";
        private const val KEY_TITLE = "title";
        private const val KEY_AUTHOR = "author";
        private const val KEY_POSITION = "position";
        private const val KEY_DURATION = "duration";

        private fun getPrefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        private fun getLastPosition(context: Context): Long {
            val prefs = getPrefs(context);
            return MediaResume.getResumePosition(prefs.getLong(KEY_POSITION, 0), prefs.getLong(KEY_DURATION, 0));
        }

        fun setLastItem(context: Context, video: IPlatformVideo) {
            val prefs = getPrefs(context);
            val editor = prefs.edit()
                .putString(KEY_URL, video.url)
                .putString(KEY_TITLE, video.name)
                .putString(KEY_AUTHOR, video.author.name)
                .putLong(KEY_DURATION, video.duration * 1000);
            if (prefs.getString(KEY_URL, null) != video.url)
                editor.putLong(KEY_POSITION, 0);
            editor.apply();
        }

        fun setLastPosition(context: Context, positionMs: Long) {
            getPrefs(context).edit().putLong(KEY_POSITION, positionMs).apply();
        }
    }
}

object MediaResume {
    //Position in milliseconds to resume at, 0 when the item had ended.
    fun getResumePosition(positionMs: Long, durationMs: Long): Long {
        return if (positionMs < 0 || (durationMs > 0 && positionMs >= durationMs - 2000)) 0 else positionMs;
    }
}
