package com.futo.platformplayer.states

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.DisplayMetrics
import android.util.Log
import android.webkit.CookieManager
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.work.*
import com.curlbind.Libcurl
import com.futo.platformplayer.*
import com.futo.platformplayer.R
import com.futo.platformplayer.UIDialogs.Action
import com.futo.platformplayer.UIDialogs.ActionStyle
import com.futo.platformplayer.UIDialogs.Companion.showDialog
import com.futo.platformplayer.activities.CaptchaActivity
import com.futo.platformplayer.activities.IWithResultLauncher
import com.futo.platformplayer.activities.MainActivity
import com.futo.platformplayer.api.media.platforms.js.DevJSClient
import com.futo.platformplayer.api.media.platforms.js.JSClient
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.background.BackgroundWorker
import com.futo.platformplayer.casting.StateCasting
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.engine.exceptions.ScriptCaptchaRequiredException
import com.futo.platformplayer.fragment.mainactivity.main.HomeFragment
import com.futo.platformplayer.fragment.mainactivity.main.SettingsFragment
import com.futo.platformplayer.fragment.mainactivity.main.SourceDetailFragment
import com.futo.platformplayer.logging.AndroidLogConsumer
import com.futo.platformplayer.logging.FileLogConsumer
import com.futo.platformplayer.logging.LogLevel
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.models.ImageVariable
import com.futo.platformplayer.receivers.AudioNoisyReceiver
import com.futo.platformplayer.services.DownloadService
import com.futo.platformplayer.stores.FragmentedStorage
import com.futo.platformplayer.stores.v2.ManagedStore
import com.futo.platformplayer.views.ToastView
import com.futo.platformplayer.polycentric.ModerationsManager
import kotlinx.coroutines.*
import java.io.File
import java.time.OffsetDateTime
import java.util.*
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/***
 * This class contains global context for unconventional cases where obtaining context is hard.
 * This context is only alive while MainActivity is active
 * Ideally StateApp.withContext is used to only run code when it is available or throw
 */
class StateApp {
    val isMainActive: Boolean get() = contextOrNull != null && contextOrNull is MainActivity; //if context is MainActivity, it means its active

    val sessionId = UUID.randomUUID().toString();


    var airplaneMode: Boolean = false
        get(){
            return field;
        }
        private set(value) {
            field = value;
        }
    val airplaneModeChanged = Event1<Boolean>();
    fun setAirMode(value: Boolean) {
        airplaneMode = value;
        airplaneModeChanged.emit(airplaneMode);
    }

    var privateMode: Boolean = false
        get(){
            return field;
        }
        private set(value) {
            field = value;
        }
    val privateModeChanged = Event1<Boolean>();
    fun setPrivacyMode(value: Boolean) {
        privateMode = value;
        privateModeChanged.emit(privateMode);
    }

    var hasMediaStoreAudioPermission: Boolean = false;
    var hasMediaStoreVideoPermission: Boolean = false;

    fun getExternalGeneralDirectory(context: Context): DocumentFile? {
        val generalUri = Settings.instance.storage.getStorageGeneralUri()
        val document = getAccessibleTreeDirectory(context, generalUri)

        if (document == null && generalUri != null) {
            Logger.w(TAG, "Stored general directory is no longer valid, clearing setting [$generalUri]")
            Settings.instance.storage.storage_general = null
            Settings.instance.save()
        }

        return document
    }
    fun changeExternalGeneralDirectory(context: IWithResultLauncher, onChanged: ((DocumentFile?)->Unit)? = null) {
        if(context is Context)
            requestDirectoryAccess(context, "General Files", "This directory is used to save auto-backups and other persistent files.", null) {
                if(it != null)
                    context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_WRITE_URI_PERMISSION.or(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                if(it != null && isValidStorageUri(context, it)) {
                    Logger.i(TAG, "Changed external general directory: ${it}");
                    Settings.instance.storage.storage_general = it.toString();
                    Settings.instance.save();

                    onChanged?.invoke(getExternalGeneralDirectory(context));
                }
                else
                    scopeOrNull?.launch(Dispatchers.Main) {
                        UIDialogs.toast("Failed to gain access to\n [${it?.lastPathSegment}]");
                    };
            };
    }
    fun getExternalDownloadDirectory(context: Context): DocumentFile? {
        val downloadUri = Settings.instance.storage.storage_download?.let { Uri.parse(it) }
        val document = getAccessibleTreeDirectory(context, downloadUri)

        if (document == null && downloadUri != null) {
            Logger.w(TAG, "Stored download directory is no longer valid, clearing setting [$downloadUri]")
            Settings.instance.storage.storage_download = null
            Settings.instance.save()
        }

        return document
    }
    fun changeExternalDownloadDirectory(context: IWithResultLauncher, onChanged: ((DocumentFile?)->Unit)? = null) {
        if(context is Context)
            requestDirectoryAccess(context, "Download Exports", "This directory is used to export downloads to for external usage.", null) {
                if(it != null)
                    context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_WRITE_URI_PERMISSION.or(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                if(it != null && isValidStorageUri(context, it)) {
                    Logger.i(TAG, "Changed external download directory: ${it}");
                    Settings.instance.storage.storage_download = it.toString();
                    Settings.instance.save();

                    onChanged?.invoke(getExternalDownloadDirectory(context));
                }
            };
    }

    private fun hasPersistedStoragePermission(context: Context, uri: Uri?): Boolean {
        if (uri == null)
            return false

        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
    }

    private fun getAccessibleTreeDirectory(context: Context, uri: Uri?): DocumentFile? {
        if (uri == null)
            return null

        if (!hasPersistedStoragePermission(context, uri))
            return null

        return try {
            val treeDocumentId = DocumentsContract.getTreeDocumentId(uri)
            val treeDocumentUri = DocumentsContract.buildDocumentUriUsingTree(uri, treeDocumentId)

            // Force a provider round-trip. If the directory was deleted, storage was removed,
            // or the URI is otherwise stale, this usually fails here.
            context.contentResolver.query(
                treeDocumentUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_FLAGS
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst())
                    return null

                val mimeTypeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                if (mimeTypeIndex >= 0) {
                    val mimeType = cursor.getString(mimeTypeIndex)
                    if (mimeType != DocumentsContract.Document.MIME_TYPE_DIR)
                        return null
                }
            } ?: return null

            val document = DocumentFile.fromTreeUri(context, uri) ?: return null

            if (!document.exists())
                return null
            if (!document.isDirectory)
                return null
            if (!document.canRead())
                return null
            if (!document.canWrite())
                return null

            document
        }
        catch (e: SecurityException) {
            Logger.w(TAG, "Storage URI is no longer accessible [$uri]", e)
            null
        }
        catch (e: IllegalArgumentException) {
            Logger.w(TAG, "Storage URI is invalid [$uri]", e)
            null
        }
        catch (e: Throwable) {
            Logger.w(TAG, "Failed to validate storage URI [$uri]", e)
            null
        }
    }

    fun isValidStorageUri(context: Context, uri: Uri?): Boolean {
        return getAccessibleTreeDirectory(context, uri) != null
    }

    //Scope
    private var _scope: CoroutineScope? = null;
    val scopeOrNull: CoroutineScope? get() {
        return _scope;
    }
    val scope: CoroutineScope get() {
        val thisScope = scopeOrNull;
        if(thisScope == null) {
            //throw IllegalStateException("Attempted to use a global lifetime scope while MainActivity is no longer available");
            Logger.w(TAG, "Attempted to use a global lifetime scope while MainActivity is no longer available, USING GLOBAL SCOPE");
            return GlobalScope;
        }
        return thisScope;
    }
    val scopeGetter: ()->CoroutineScope get() {
        return {scope};
    }

    var displayMetrics: DisplayMetrics? = null;

    //Context
    private var _context: Context? = null;
    val contextOrNull: Context? get() {
        return _context;
    }
    val context: Context get() {
        val thisContext = contextOrNull
            ?: throw IllegalStateException("Attempted to use a global context while MainActivity is no longer available");
        return thisContext;
    }
    val activity: MainActivity? get() {
        val context = contextOrNull;
        if(context is MainActivity)
            return context;
        return null;
    }

    private var _mainId: String? = null;

    //Files
    private var _tempDirectory: File? = null;
    private var _cacheDirectory: File? = null;
    private var _persistentDirectory: File? = null;

    //Network
    private var _lastMeteredState: Boolean = false;
    private var _connectivityManager: ConnectivityManager? = null;
    private var _lastNetworkState: NetworkState = NetworkState.UNKNOWN;
    private var _lastConnectivityChange: OffsetDateTime? = null;
    val lastConnectivityChange
        get() = _lastConnectivityChange;

    //Logging
    private var _fileLogConsumer: FileLogConsumer? = null;

    //Receivers
    private var _receiverBecomingNoisy: AudioNoisyReceiver? = null;

    val onConnectionAvailable = Event0();
    @Volatile
    var hasDefaultNetwork: Boolean = false
        private set;
    @Volatile
    var isDefaultNetworkValidated: Boolean = false
        private set;
    val preventPictureInPicture = Event0();

    fun getTempDirectory(): File {
        return _tempDirectory!!;
    }
    fun getTempFile(extension: String? = null): File {
        val name = UUID.randomUUID().toString() +
                if(extension != null)
                    ".${extension}"
                else
                    "";

        return File(_tempDirectory, name);
    }

    fun getPersistFile(extension: String? = null): File {
        val name = UUID.randomUUID().toString() +
                if(extension != null)
                    ".${extension}"
                else
                    "";

        return File(_persistentDirectory, name);
    }

    fun isCurrentMetered(): Boolean {
        ensureConnectivityManager();
        return _connectivityManager?.isActiveNetworkMetered ?: throw IllegalStateException("Connectivity manager not available");
    }
    fun isNetworkState(vararg states: NetworkState): Boolean {
        return states.contains(getCurrentNetworkState());
    }
    fun getCurrentNetworkState(): NetworkState {
        var state = NetworkState.DISCONNECTED;

        ensureConnectivityManager();
        _connectivityManager?.activeNetwork?.let {
            val networkCapabilities = _connectivityManager?.getNetworkCapabilities(it) ?: throw IllegalStateException("Connectivity manager could not be found");

            val connected = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);

            if(connected && networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                state = NetworkState.ETHERNET;
                return@let;
            }
            if(connected && networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                state = NetworkState.WIFI;
                return@let;
            }
            if(connected && networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                state = NetworkState.CELLULAR;
                return@let;
            }
        }
        return state;
    }

    fun requestFileReadAccess(activity: IWithResultLauncher, path: Uri?, contentType: String, handle: (DocumentFile?)->Unit) {
        if(activity is Context) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT);
            if(path != null)
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, path);
            intent.flags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                .or(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setType(contentType);
            activity.launchForResult(intent, 98) {
                if(it.resultCode == Activity.RESULT_OK) {
                    val uri = it.data?.data;
                    if(uri != null)
                        handle(DocumentFile.fromSingleUri(activity, uri));
                }
                else
                    UIDialogs.showDialogOk(context, R.drawable.ic_security_pred, "No access granted");
            };
        }
    }
    fun requestFileCreateAccess(activity: IWithResultLauncher, path: Uri?, contentType: String, handle: (DocumentFile?)->Unit) {
        if(activity is Context) {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT);
            if(path != null)
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, path);
            intent.flags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                .or(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setType(contentType);
            activity.launchForResult(intent, 98) {
                if(it.resultCode == Activity.RESULT_OK) {
                    val uri = it.data?.data;
                    if(uri != null)
                        handle(DocumentFile.fromSingleUri(activity, uri));
                }
                else
                    UIDialogs.showDialogOk(context, R.drawable.ic_security_pred, "No access granted");
            };
        }
    }
    fun requestDirectoryAccess(activity: IWithResultLauncher, name: String, purpose: String? = null, path: Uri?, handle: (Uri?)->Unit) {
        return requestDirectoryAccess(activity, name, purpose, path, handle, false);
    }
    fun requestDirectoryAccess(activity: IWithResultLauncher, name: String, purpose: String? = null, path: Uri?, handle: (Uri?) -> Unit, skipDialog: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                requestDirectoryAccess(activity, name, purpose, path, handle, skipDialog)
            }
            return
        }

        if (activity is Context) {
            if (skipDialog) {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                if (path != null) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, path)
                intent.flags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    .or(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .or(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    .or(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)

                activity.launchForResult(intent, 99) {
                    if (it.resultCode == Activity.RESULT_OK) handle(it.data?.data)
                    else UIDialogs.showDialogOk(context, R.drawable.ic_security_pred, "No access granted")
                }
            } else {
                UIDialogs.showDialog(activity, R.drawable.ic_security, "Directory required for\n${name}", "Please select a directory for ${name}.\n${purpose}".trim(), null, 0,
                    UIDialogs.Action("Cancel", {}),
                    UIDialogs.Action("Ok", {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        if (path != null) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, path)
                        intent.flags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            .or(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            .or(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            .or(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)

                        activity.launchForResult(intent, 99) {
                            if (it.resultCode == Activity.RESULT_OK) handle(it.data?.data)
                            else UIDialogs.showDialogOk(context, R.drawable.ic_security_pred, "No access granted")
                        }
                    }, UIDialogs.ActionStyle.PRIMARY)
                )
            }
        }
    }

    //Lifecycle
    fun setGlobalContext(context: Context, coroutineScope: CoroutineScope? = null, mainId: String? = null) {
        _mainId = mainId;
        _context = context;
        _scope = coroutineScope
        Logger.w(TAG, "Scope initialized ${(coroutineScope != null)}\n ${Log.getStackTraceString(Throwable())}")

    }

    fun initializeFiles(force: Boolean = false) {
        if(force || !FragmentedStorage.isInitialized) {
            FragmentedStorage.initialize(context.filesDir);
            _tempDirectory = File(context.filesDir, "temp");
            if (_tempDirectory?.exists() == true) {
                Logger.i(TAG, "Deleting ${_tempDirectory?.listFiles()?.size} temp files");
                _tempDirectory?.deleteRecursively();
            }
            _tempDirectory?.mkdirs();
            _cacheDirectory = File(context.filesDir, "cache");
            if(_cacheDirectory?.exists() == false)
                _cacheDirectory?.mkdirs();
            _persistentDirectory = File(context.filesDir, "persist");
            if(_persistentDirectory?.exists() == false) {
                _persistentDirectory?.mkdirs();
            }
        }
    }

    /***
     * This method starts a background context, should only be used under the assumption that your app is not active (eg. Scheduled background worker)
     */
    suspend fun startBackground(context: Context, withFiles: Boolean, withPlugins: Boolean, backgroundWorker: suspend () -> Unit) {
        withContext(Dispatchers.IO) {
            backgroundStarting(context, this, withFiles, withPlugins);
            try {
                backgroundWorker();
            }
            catch (ex: Throwable) {
                Logger.e(TAG, "Background work failed: ${ex.message}", ex);
                throw ex;
            }
            finally {
                backgroundStopping(context);
            }
        }
    }
    suspend fun backgroundStarting(context: Context, scope: CoroutineScope, withFiles: Boolean, withPlugins: Boolean) {
        if(contextOrNull == null) {
            Logger.i(TAG, "BACKGROUND STATE: Starting");
            if(!Logger.hasConsumers && (BuildConfig.DEBUG)) {
                Logger.i(TAG, "BACKGROUND STATE: Initialize logger");
                Logger.setLogConsumers(listOf(AndroidLogConsumer()));
            }

            Logger.i(TAG, "BACKGROUND STATE: Initialize context");
            setGlobalContext(context, scope);

            if(withFiles) {
                Logger.i(TAG, "BACKGROUND STATE: Initialize files");
                initializeFiles();
            }

            if (withPlugins) {
                Logger.i(TAG, "BACKGROUND STATE: Initialize plugins");
                StatePlatform.instance.updateAvailableClients(context, true);
            }
        }
    }
    fun backgroundStopping(context: Context) {
        if(contextOrNull == context || contextOrNull == null) {
            Logger.i(TAG, "STOPPING BACKGROUND STATE");
            StatePlatform.instance.disableAllClients();
            dispose();
        }
    }

    fun mainAppStarting(context: Context) {
        Logger.i(TAG, "MainApp Starting");
        initializeFiles(true);

        _scope?.launch(Dispatchers.IO) {
            try {
                val caFile = AppCaUpdater.ensureCaBundle(context)
                Libcurl.setDefaultCAPath(caFile.absolutePath)
                Logger.i(TAG, "Libcurl initialized")
            } catch (t: Throwable) {
                Logger.e(TAG, "Failed to initialize Libcurl", t);
            }
        }

        if(Settings.instance.plugins.shouldClearWebviewCookies()) {
            try {
                Logger.i(TAG, "Clearing cookies on startup");
                val cookieManager: CookieManager =
                    CookieManager.getInstance();
                cookieManager.removeAllCookies(null);
            } catch (ex: Throwable) {
                Logger.e(SourceDetailFragment.Companion.TAG, "Failed to clear cookies", ex);
            }
        }

        Logger.i(TAG, "MainApp Starting: Initializing [ModerationsManager]");
        ModerationsManager.initialize(context);


        val logFile = File(context.filesDir, "log.txt");
        if (Settings.instance.logging.logLevel > LogLevel.NONE.value) {
            val fileLogConsumer = FileLogConsumer(logFile, LogLevel.fromInt(Settings.instance.logging.logLevel), false);
            Logger.setLogConsumers(listOf(
                AndroidLogConsumer(),
                fileLogConsumer
            ));

            _fileLogConsumer = fileLogConsumer;
        } else if (BuildConfig.DEBUG) {
            if (logFile.exists()) {
                logFile.delete();
            }

            Logger.setLogConsumers(listOf(AndroidLogConsumer()));
        }
        StatePayment.instance.initialize();

        Logger.i(TAG, "MainApp Starting: Initializing [Polycentric]");
        StatePolycentric.instance.load(context);

        Logger.i(TAG, "MainApp Starting: Initializing [Connectivity]");
        displayMetrics = context.resources.displayMetrics;
        ensureConnectivityManager(context);

        Logger.i(TAG, "MainApp Starting: Cleaning up unused downloads");
        StateDownloads.instance.cleanupDownloads();


        Logger.i(TAG, "MainApp Starting: Initializing [Telemetry]");
        if (!BuildConfig.DEBUG) {
            StateTelemetry.instance.initialize();
            StateTelemetry.instance.upload();
        }

        if (Settings.instance.synchronization.enabled) {
            StateSync.instance.start(context)
        }

        SettingsFragment.onClosed.subscribe {
            if (Settings.instance.synchronization.enabled) {
                StateSync.instance.start(context)
            } else {
                StateSync.instance.stop()
            }
        }

        Logger.onLogSubmitted.subscribe {
            scopeOrNull?.launch(Dispatchers.Main) {
                try {
                    if (!it.isNullOrEmpty()) {
                        (StateApp.instance.activity ?: contextOrNull)?.let { c ->
                            val okButtonAction = Action(c.getString(R.string.ok), {}, ActionStyle.PRIMARY)
                            val copyButtonAction = Action(c.getString(R.string.copy), {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Log id", it)
                                clipboard.setPrimaryClip(clip)
                            }, ActionStyle.NONE)

                            showDialog(c, R.drawable.ic_error, "Uploaded $it", null, null, 0, copyButtonAction, okButtonAction)
                        }
                    } else {
                        UIDialogs.toast("Failed to upload");
                    }
                } catch (e: Throwable) {
                    Logger.e(TAG, "Failed to show toast", e)
                }
            }
        }
    }
    fun mainAppStarted(context: Context) {
        Logger.i(TAG, "MainApp Started");

        //Start loading cache
        instance.scopeOrNull?.launch(Dispatchers.IO) {
            try {
                Logger.i(TAG, "MainApp Started: Initializing [ChannelContentCache]");
                val time = measureTimeMillis {
                    StateCache.instance;
                }
                Logger.i(TAG, "ChannelContentCache initialized in ${time}ms");
            } catch (e: Throwable) {
                Logger.e(TAG, "Failed to load announcements.", e)
            }
        }

        if(SettingsDev.instance.developerMode && SettingsDev.instance.devServerSettings.devServerOnBoot)
            StateDeveloper.instance.runServer();

        Logger.i(TAG, "MainApp Started: Check [Migration (Subscriptions)]");
        if(StateSubscriptions.instance.shouldMigrate())
            StateSubscriptions.instance.tryMigrateIfNecessary();
        try {
            StateSubscriptions.instance.repairChannelUrls();
        }
        catch(ex: Throwable) {
            Logger.e(TAG, "Failed to repair subscription urls", ex);
        }

        StateDownloads.instance.resumePlaylistExports();

        if(Settings.instance.downloads.shouldDownload()) {
            Logger.i(TAG, "MainApp Started: Check [Downloads]");
            StateDownloads.instance.checkForOutdatedPlaylists();

            StateDownloads.instance.getDownloadPlaylists();
            if (!StateDownloads.instance.getDownloading().isEmpty())
                DownloadService.getOrCreateService(context);
        }

        scopeOrNull?.launch(Dispatchers.IO) {
            StateUpdate.instance.cleanupOldApks(context)
        }

        if (Settings.instance.autoUpdate.isAutoUpdateEnabled()) {
            if (Settings.instance.autoUpdate.shouldBackgroundDownload) {
                Logger.i(TAG, "MainApp Started: Initialize [AutoUpdate Background]");
                scopeOrNull?.launch(Dispatchers.IO) {
                    StateUpdate.instance.seedUiFromDisk(context)
                }
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build();

                val periodicRequest = PeriodicWorkRequest.Builder(
                    UpdateCheckWorker::class.java,
                    12, TimeUnit.HOURS
                )
                    .setConstraints(constraints)
                    .build();

                val wm = getWorkManager(context);
                wm.enqueueUniquePeriodicWork(
                    UpdateCheckWorker.UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    periodicRequest
                );

                val oneTimeRequest = OneTimeWorkRequest.Builder(UpdateCheckWorker::class.java)
                    .setConstraints(constraints)
                    .build();
                wm.enqueue(oneTimeRequest);
            } else {
                Logger.i(TAG, "MainApp Started: Initialize [AutoUpdate]");
                scopeOrNull?.launch(Dispatchers.IO) {
                    StateUpdate.instance.checkForUpdates(context, false)
                }
            }
        } else {
            Logger.i(TAG, "AutoUpdate disabled");
        }

        Logger.i(TAG, "MainApp Started: Initialize [Noisy]");
        _receiverBecomingNoisy?.let {
            _receiverBecomingNoisy = null;
            try {
                context.unregisterReceiver(it);
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to unregister receiver.", e)
            }
        }
        _receiverBecomingNoisy = AudioNoisyReceiver();
        context.registerReceiver(_receiverBecomingNoisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));

        //Migration
        Logger.i(TAG, "MainApp Started: Check [Migrations]");

        scopeOrNull?.launch(Dispatchers.IO) {
            try {
                migrateStores(context, listOf(
                    StateSubscriptions.instance.toMigrateCheck(),
                    StatePlaylists.instance.toMigrateCheck()
                ).flatten(), 0)
            } catch (e: Throwable) {
                Logger.e(TAG, "Failed to migrate stores")
            }
        }

        if(Settings.instance.subscriptions.fetchOnAppBoot) {
            scope.launch(Dispatchers.IO) {
                Logger.i(TAG, "MainApp Started: Fetch [Subscriptions]");
                val subRequestCounts = StateSubscriptions.instance.getSubscriptionRequestCount();
                val reqCountStr = subRequestCounts.map { "    ${it.key.config.name}: ${it.value}/${it.key.getSubscriptionRateLimit()}" }.joinToString("\n");
                val isBelowRateLimit = !subRequestCounts.any { clientCount ->
                    clientCount.key.getSubscriptionRateLimit()?.let { rateLimit -> clientCount.value > rateLimit } == true
                };
                if (isBelowRateLimit) {
                    Logger.w(TAG, "Subscriptions request on boot, request counts:\n${reqCountStr}");
                    delay(5000);
                    scopeOrNull?.let {
                        if(StateSubscriptions.instance.getOldestUpdateTime().getNowDiffMinutes() > 5)
                            StateSubscriptions.instance.updateSubscriptionFeed(it, false);
                    }
                }
                else
                    Logger.w(TAG, "Too many subscription requests required:\n${reqCountStr}");
            }
        }

        Logger.i(TAG, "MainApp Started: Initialize [BackgroundWork]");
        val interval = Settings.instance.subscriptions.getSubscriptionsBackgroundIntervalMinutes();
        scheduleBackgroundWork(context, interval != 0, interval);

        Logger.i(TAG, "MainApp Started: Initialize [AutoBackup]");
        if(!Settings.instance.backup.didAskAutoBackup && !Settings.instance.backup.shouldAutomaticBackup()) {
            StateAnnouncement.instance.registerAnnouncement("backup", "Set Automatic Backup", "Configure daily backups of your data to restore in case of catastrophic failure.", AnnouncementType.SESSION, null, null, "Configure", {
                if(context is IWithResultLauncher && !Settings.instance.storage.isStorageMainValid(context)) {
                    UIDialogs.toast("Missing general directory");
                    changeExternalGeneralDirectory(context) {
                        UIDialogs.showAutomaticBackupDialog(context);
                        StateAnnouncement.instance.deleteAnnouncement("backup");
                    };
                }
                else {
                    UIDialogs.showAutomaticBackupDialog(context);
                    StateAnnouncement.instance.deleteAnnouncement("backup");
                }
            }, "No Backup", {
                Settings.instance.backup.didAskAutoBackup = true;
                Settings.instance.save();
            });
        }
        else if(Settings.instance.backup.didAskAutoBackup && Settings.instance.backup.shouldAutomaticBackup() && !Settings.instance.storage.isStorageMainValid(context)) {
            if(context is IWithResultLauncher) {
                Logger.i(TAG, "Backup set without general directory, please select general external directory");
                changeExternalGeneralDirectory(context) {
                    Logger.i(TAG, "Directory set, Auto-backup should resume to this location");
                };
            }
        }

        Logger.i(TAG, "MainApp Started: Initialize [Announcements]");
        instance.scopeOrNull?.launch(Dispatchers.IO) {
            try {
                StateAnnouncement.instance.loadAnnouncements();
            } catch (e: Throwable) {
                Logger.e(TAG, "Failed to load announcements.", e)
            }
        }

        if (BuildConfig.IS_PLAYSTORE_BUILD) {
            StateAnnouncement.instance.registerAnnouncement(
                "playstore-version",
                "Playstore version",
                "This version is the playstore version of the app. Your experience will be more limited.",
                AnnouncementType.SESSION_RECURRING
            );
        }

        StateAnnouncement.instance.registerDefaultHandlerAnnouncement();
        Logger.i(TAG, "MainApp Started: Finished");

        StatePlaylists.instance.toMigrateCheck();

        if(StateHistory.instance.shouldMigrateLegacyHistory())
            StateHistory.instance.migrateLegacyHistory();

        scopeOrNull?.launch(Dispatchers.IO) {
            val updateAvailable = StatePlugins.instance.checkForUpdates()

            withContext(Dispatchers.Main) {
                val toNotify = mutableListOf<Pair<SourcePluginConfig, SourcePluginConfig>>();
                for(update in updateAvailable) {
                    if(!StatePlatform.instance.isClientEnabled(update.first.id) &&
                        StatePlugins.instance.getPlugins().none { it.templateId == update.first.id && StatePlatform.instance.isClientEnabled(it.config.id) })
                        continue;
                    if(StatePlugins.instance.canAutomaticallyUpdate(update.first.id))
                        StateAnnouncement.instance.tryAutoUpdatePlugin(update.first, update.second);
                    else
                        toNotify.add(update);
                }

                if(toNotify.isNotEmpty()) {
                    UIDialogs.appToast(
                        ToastView.Toast(toNotify
                            .map { " - " + it.first.name }
                            .joinToString("\n"),
                            true,
                            null,
                            "Plugin updates available"
                        ));

                    for(update in toNotify)
                        StateAnnouncement.instance.registerPluginUpdate(update.first, update.second);
                }
            }
        }

        scopeOrNull?.launch(Dispatchers.IO) {
            val enabledPlugins = StatePlatform.instance.getEnabledClients();
            for(plugin in enabledPlugins) {
                try {
                    if(plugin is JSClient) {
                        if(plugin.descriptor.appSettings.sync.enableHistorySync == true)
                            StateHistory.instance.syncRemoteHistory(plugin);
                    }
                } catch (ex: Throwable) {
                    Logger.e(TAG, "Failed to update remote history for ${plugin.name}", ex);
                }
            }
        }
    }

    fun mainAppStartedWithExternalFiles(context: Context) {
        if(!Settings.instance.didFirstStart) {
            if(StateBackup.hasAutomaticBackup()) {
                UIDialogs.showAutomaticRestoreDialog(context, if(context is LifecycleOwner) context.lifecycleScope else scope);
            }


            Settings.instance.didFirstStart = true;
            Settings.instance.save();
        }
        /*
        if(!Settings.instance.comments.didAskPolycentricDefault) {
            UIDialogs.showDialog(context, R.drawable.harbor_logo, "Default Comment Section", "Grayjay supports 2 comment sections, the Platform comments and Harbor comments. You can easily toggle between them, but which would you like to be selected by default? This choice can be changed in settings.\n\nHarbor is still under active development.", null, 1,
                UIDialogs.Action("Harbor", {
                    Settings.instance.comments.didAskPolycentricDefault = true;
                    Settings.instance.comments.defaultCommentSection = 0;
                    Settings.instance.save();
                }, UIDialogs.ActionStyle.PRIMARY, true),
                UIDialogs.Action("Platform", {
                    Settings.instance.comments.didAskPolycentricDefault = true;
                    Settings.instance.comments.defaultCommentSection = 1;
                    Settings.instance.save();
                }, UIDialogs.ActionStyle.PRIMARY, true))
        }*/
        if(Settings.instance.backup.shouldAutomaticBackup()) {
            try {
                StateBackup.startAutomaticBackup();
            }
            catch(ex: Throwable) {
                Logger.e("StateApp", "Automatic backup failed", ex);
                UIDialogs.toast(context, "Automatic backup failed due to:\n" + ex.message);
            }
        }
        else
            Logger.i("StateApp", "No AutoBackup configured");
    }

    fun scheduleBackgroundWork(context: Context, active: Boolean = true, intervalMinutes: Int = 60 * 12) {
        try {
            val wm = getWorkManager(context);

            if (active) {
                if (BuildConfig.DEBUG)
                    UIDialogs.toast(context, "Scheduling background every ${intervalMinutes} minutes");

                val req = PeriodicWorkRequest.Builder(BackgroundWorker::class.java, intervalMinutes.toLong(), TimeUnit.MINUTES, 5, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build();
                wm.enqueueUniquePeriodicWork("backgroundSubscriptions", ExistingPeriodicWorkPolicy.UPDATE, req);
            } else {
                wm.cancelUniqueWork("backgroundSubscriptions");
            }
        } catch (e: Throwable) {
            Logger.e(TAG, "Failed to schedule background subscription updates.", e)
            UIDialogs.toast(context, "Background subscription update failed: " + e.message)
        }
    }



    private suspend fun migrateStores(context: Context, managedStores: List<ManagedStore<*>>, index: Int) {
        if(managedStores.size <= index)
            return;
        val store = managedStores[index];
        if(store.hasMissingReconstructions()) {
            withContext(Dispatchers.Main) {
                try {
                    UIDialogs.showMigrateDialog(context, store) {
                        scopeOrNull?.launch(Dispatchers.IO) {
                            try {
                                migrateStores(context, managedStores, index + 1);
                            } catch (e: Throwable) {
                                Logger.e(TAG, "Failed to migrate store", e)
                            }
                        }
                    }
                } catch (e: Throwable) {
                    Logger.e(TAG, "Failed to migrate stores", e)
                }
            }
        } else
            migrateStores(context, managedStores, index + 1);
    }

    fun mainAppDestroyed(context: Context, mainId: String? = null) {
        if (mainId != null && (_mainId != mainId || _mainId == null))
            return
        Logger.i(TAG, "App ended");
        _receiverBecomingNoisy?.let {
            _receiverBecomingNoisy = null;
            try {
                context.unregisterReceiver(it);
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to unregister receiver.", e)
            }
        }

        Logger.i(TAG, "Unregistered network callback on connectivityManager.")
        _connectivityManager?.unregisterNetworkCallback(_connectivityEvents);
        _connectivityManager?.unregisterNetworkCallback(_defaultNetworkEvents);

        StatePlayer.instance.closeMediaSession();
        StateCasting.instance.stop();
        StateSync.instance.stop();
        StatePolycentric.dispose();
        StatePlayer.dispose();
        Companion.dispose();
        _fileLogConsumer?.close();
    }

    fun dispose(){
        _context = null;
        // _scope = null;
        Logger.w(TAG, "StateApp disposed: ${Log.getStackTraceString(Throwable())}")
    }

    private val _connectivityEvents = object : ConnectivityManager.NetworkCallback() {
        override fun onUnavailable() {
            super.onUnavailable();
            Logger.i(TAG, "_connectivityEvents onUnavailable");

            updateNetworkState();
        }

        override fun onLost(network: Network) {
            super.onLost(network);
            Logger.i(TAG, "_connectivityEvents onLost");

            updateNetworkState();
        }

        override fun onAvailable(network: Network) {
            super.onAvailable(network);
            Logger.i(TAG, "_connectivityEvents onAvailable");

            updateNetworkState();
        }
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            super.onCapabilitiesChanged(network, networkCapabilities);

            updateNetworkState();

            try {
                if(FragmentedStorage.isInitialized && Settings.instance.downloads.shouldDownload())
                    StateDownloads.instance.checkForDownloadsTodos();
            } catch(ex: Throwable) {
                Logger.w(TAG, "Failed to handle capabilities changed event", ex);
            }
        }

        private fun updateNetworkState() {
            try {
                val beforeNetworkState = _lastNetworkState;
                val beforeMeteredState = _lastMeteredState;
                _lastNetworkState = getCurrentNetworkState();
                _lastMeteredState = isCurrentMetered();
                if(beforeNetworkState != _lastNetworkState || beforeMeteredState != _lastMeteredState) {
                    Logger.i(TAG, "Network capabilities changed (State: ${_lastNetworkState}, Metered: ${_lastMeteredState})");
                    _lastConnectivityChange = OffsetDateTime.now();
                }

            } catch(ex: Throwable) {
                Logger.w(TAG, "Failed to update network state", ex);
            }
        }
    };
    private val _defaultNetworkEvents = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            hasDefaultNetwork = true;
            isDefaultNetworkValidated = false;
            emitConnectionAvailable();
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val isValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            if (isValidated == isDefaultNetworkValidated)
                return;

            isDefaultNetworkValidated = isValidated;
            if (isValidated)
                emitConnectionAvailable();
        }

        override fun onLost(network: Network) {
            hasDefaultNetwork = false;
            isDefaultNetworkValidated = false;
        }

        private fun emitConnectionAvailable() {
            scopeOrNull?.launch(Dispatchers.Main) {
                try {
                    onConnectionAvailable.emit();
                } catch (e: Throwable) {
                    Logger.e(TAG, "Failed to emit onConnectionAvailable", e)
                }
            };
        }
    };

    fun recheckDefaultNetwork() {
        try {
            val manager = _connectivityManager ?: return;
            manager.reportNetworkConnectivity(manager.activeNetwork ?: return, false);
        } catch (e: Throwable) {
            Logger.w(TAG, "Failed to recheck network", e);
        }
    }
    private fun ensureConnectivityManager(context: Context? = null) {
        if(_connectivityManager == null) {
            _connectivityManager =
                (context ?: contextOrNull)?.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager?
                    ?: throw IllegalStateException("Connectivity manager could not be found");

            val netReq = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build();
            _connectivityManager!!.registerNetworkCallback(netReq, _connectivityEvents);
            _connectivityManager!!.registerDefaultNetworkCallback(_defaultNetworkEvents);
        }
    }

    private var hasCaptchaDialog = false;
    fun handleCaptchaException(client: JSClient, exception: ScriptCaptchaRequiredException) {
        Logger.w(HomeFragment.TAG, "[${client.name}] Plugin captcha required.", exception);

        scopeOrNull?.launch(Dispatchers.Main) {
            if(hasCaptchaDialog)
                return@launch;
            hasCaptchaDialog = true;
            UIDialogs.showConfirmationDialog(context, "Captcha required\nPlugin [${client.config.name}]", {
                CaptchaActivity.showCaptcha(context, client.config, exception.url, exception.body) {
                    hasCaptchaDialog = false;

                    if(client is DevJSClient) {
                        client.setCaptcha(it);
                        client.recreate(context);
                    }
                    else {
                        StatePlugins.instance.setPluginCaptcha(client.config.id, it);
                        scopeOrNull?.launch(Dispatchers.IO) {
                            try {
                                StatePlatform.instance.reloadClient(context, client.config.id);
                            } catch (e: Throwable) {
                                Logger.e(SourceDetailFragment.TAG, "Failed to reload client.", e)
                            }
                        }
                    }
                }
            }, {
                hasCaptchaDialog = false;
            })
        }
    }

    fun getLocaleContext(baseContext: Context?): Context? {
        val locale = getLocaleSetting(baseContext);
        try {

            if (baseContext != null && locale != null) {
                val config = baseContext.resources.configuration;
                config.setLocale(locale);
                return baseContext.createConfigurationContext(config);
            }
            return baseContext;
        }
        catch (ex: Throwable) {
            Logger.e(TAG, "Failed to load locale", ex);
            return baseContext;
        }
    }
    fun getLocaleSetting(context: Context?): Locale? {
        return context?.getSharedPreferences("language", Context.MODE_PRIVATE)
                ?.getString("language", null)
                ?.let { Locale(it) };
    }
    fun setLocaleSetting(context: Context?, locale: String?) {
        context?.getSharedPreferences("language", Context.MODE_PRIVATE)
            ?.edit()
            ?.putString("language", locale)
            ?.apply();
    }

    companion object {
        private val TAG = "StateApp";

        fun getWorkManager(context: Context): WorkManager {
            if (!WorkManager.isInitialized()) {
                try {
                    WorkManager.initialize(context.applicationContext, androidx.work.Configuration.Builder().build());
                } catch (ex: IllegalStateException) {
                    Logger.w(TAG, "WorkManager initialize raced", ex);
                }
            }
            return WorkManager.getInstance(context);
        }
        @SuppressLint("StaticFieldLeak") //This is only alive while MainActivity is alive
        private var _instance : StateApp? = null;
        val instance : StateApp
            get(){
            if(_instance == null)
                _instance = StateApp();
            return _instance!!;
        };

        fun dispose(){
            val instance = _instance;
            _instance = null;
            instance?.dispose();
            Logger.i(TAG, "StateApp has been disposed");
        }

        fun withContext(handle: (Context)->Unit) {
            val context = _instance?.contextOrNull;
            if(context != null)
                handle(context);
        }
        fun withContext(throwIfNotAvailable: Boolean, handle: (Context)->Unit) {
            if(!throwIfNotAvailable)
                withContext(handle);
            val context = _instance?.contextOrNull;
            if(context != null)
                handle(context);
            else if(throwIfNotAvailable)
                throw IllegalStateException("Attempted to use a global context while MainActivity is no longer available");
        }
    }


    enum class NetworkState {
        UNKNOWN,
        DISCONNECTED,
        CELLULAR,
        WIFI,
        ETHERNET
    }
}