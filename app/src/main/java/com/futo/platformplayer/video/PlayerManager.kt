package com.futo.platformplayer.video

import android.media.session.PlaybackState
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerManager {
    private var _currentView: PlayerView? = null;
    private val _stateMap = HashMap<String, PlayerState>();
    private var _currentState: PlayerState? = null;
    val currentState: PlayerState get() {
        if(_currentState == null)
            throw java.lang.IllegalStateException("Attempted to access CurrentState while no state is set");
        else
            return _currentState!!;
    };

    val player: ExoPlayer;

    var isWaitingForConnection: Boolean = false;

    constructor(exoPlayer: ExoPlayer) {
        this.player = exoPlayer;
    }


    fun getPlaybackStateCompat() : Int {
        return when(player.playbackState) {
            ExoPlayer.STATE_READY -> if(player.playWhenReady) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED;
            ExoPlayer.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING;
            else -> if(isWaitingForConnection) PlaybackStateCompat.STATE_BUFFERING else PlaybackState.STATE_NONE
        }
    }

    @Synchronized
    fun attach(view: PlayerView, stateName: String) {
        if (view != _currentView) {
            _currentView?.player = null
            _currentView = null
            switchState(stateName)
            view.player = player
            _currentView = view
        }
    }

    fun detach() {
        _currentView?.player = null
        _currentView = null
    }

    fun getState(name: String): PlayerState {
        if(!_stateMap.containsKey(name))
            _stateMap[name] = PlayerState();
        return _stateMap[name]!!;
    }
    fun modifyState(name: String, cb: (PlayerState) -> Unit) {
        val state = getState(name);
        val previousListener = state.listener;
        cb(state);
        if(_currentState == state) {
            applyState(state);
            val newListener = state.listener;
            if(previousListener !== newListener) {
                if(previousListener != null)
                    player.removeListener(previousListener);
                if(newListener != null)
                    player.addListener(newListener);
            }
        }
    }
    fun switchState(name: String) {
        val newState = getState(name);
        applyState(newState);

        if(_currentState != newState) {

            if(_currentState?.listener != null)
                player.removeListener(_currentState!!.listener!!);
            if(newState.listener != null)
                player.addListener(newState.listener!!);

            _currentState = newState;
        }
    }
    fun applyState(state: PlayerState) {
        player.volume = if(state.muted) 0f else state.volume;
    }

    fun setMuted(muted: Boolean) {
        currentState.muted = muted;
        applyState(currentState);
    }
    fun setVolume(volume: Float) {
        currentState.volume = volume;
        applyState(currentState);
    }
    fun setListener(listener: Player.Listener) {
        if(currentState.listener == listener)
            return;
        if(currentState.listener != null)
            player.removeListener(currentState.listener!!);
        currentState.listener = listener;
        player.addListener(listener);
    }

    fun release(){
        player.release();
    }

    class PlayerState {
        var muted: Boolean = false;
        var volume: Float = 1f;

        var listener: Player.Listener? = null;
    }
}