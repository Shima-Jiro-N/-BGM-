package com.hoshinotsubasa.bgm.capture

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hoshinotsubasa.bgm.MainActivity
import com.hoshinotsubasa.bgm.audio.BgmPlaybackService
import com.hoshinotsubasa.bgm.data.BgmSettingsStore
import com.hoshinotsubasa.bgm.data.GameScene
import com.hoshinotsubasa.bgm.diagnostics.DiagLogger
import com.hoshinotsubasa.bgm.recognition.DebugScene
import com.hoshinotsubasa.bgm.recognition.SceneRecognizer

class ScreenCaptureService : Service() {
    companion object {
        private const val CH = "screen_capture_channel"
        private const val NID = 1001
        private const val A_START = "com.hoshinotsubasa.bgm.capture.ACTION_START"
        private const val A_STOP = "com.hoshinotsubasa.bgm.capture.ACTION_STOP"
        private const val A_REG_LOBBY = "com.hoshinotsubasa.bgm.capture.ACTION_REG_LOBBY"
        private const val A_REG_CUSTOM = "com.hoshinotsubasa.bgm.capture.ACTION_REG_CUSTOM"
        private const val EX_DELAY = "extra_reg_delay_ms"
        private const val EX_CODE = "extra_result_code"
        private const val EX_DATA = "extra_result_data"
        private const val INTERVAL_MS = 350L
        private const val LONG_EDGE = 480

        fun start(c: Context, code: Int, data: Intent) {
            ContextCompat.startForegroundService(c, Intent(c, ScreenCaptureService::class.java).apply { action = A_START; putExtra(EX_CODE, code); putExtra(EX_DATA, data) })
        }
        fun stop(c: Context) { c.stopService(Intent(c, ScreenCaptureService::class.java)) }

        /** デバッグ画面などから「いまから delayMs 後の画面を scene として登録」を依頼する(画面取得が動いているときだけ有効) */
        fun requestRegister(c: Context, scene: DebugScene, delayMs: Long) {
            c.startService(Intent(c, ScreenCaptureService::class.java).apply { action = if (scene == DebugScene.CUSTOM_ROOM) A_REG_CUSTOM else A_REG_LOBBY; putExtra(EX_DELAY, delayMs) })
        }
    }

    private val mh = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val recognizer = SceneRecognizer(
        onMessage = { msg -> mh.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() } },
        onSceneConfirmed = { sc -> mh.post { onScene(sc) } }
    )
    private var ht: HandlerThread? = null
    private var ch: Handler? = null
    private var proj: MediaProjection? = null
    private var vdisp: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var reuseBmp: Bitmap? = null
    private var padBmp: Bitmap? = null
    private var curW = 0; private var curH = 0; private var lastMs = 0L; private var lastMemMs = 0L; private var cnt = 0; private var lastDisp = Int.MIN_VALUE
    @Volatile private var released = false

    private val projCb = object : MediaProjection.Callback() {
        override fun onStop() {
            DiagLogger.logEvent(applicationContext, "CAP", "MediaProjection.Callback.onStop()")
            mh.post { if (!released) { CaptureStateHolder.markStoppedBySystem("画面共有が終了されました。"); BgmPlaybackService.stopIfAuto(applicationContext); releaseAll(); stopSelf() } }
        }
    }
    private val dispCb = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (lastDisp != id) { lastDisp = id; DiagLogger.logEvent(applicationContext, "CAP", "onDisplayChanged id=$id") }
            ch?.post { if (!released && proj != null) reconfig(id) }
        }
    }

    override fun onCreate() { super.onCreate(); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, "画面取得", NotificationManager.IMPORTANCE_LOW)) }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DiagLogger.logEvent(applicationContext, "CAP", "cmd=${intent?.action}")
        val act = intent?.action
        if (act == A_STOP) { CaptureStateHolder.markStoppedByUser(); BgmPlaybackService.stopIfAuto(applicationContext); releaseAll(); stopSelf(); return START_NOT_STICKY }
        if (act == A_REG_LOBBY || act == A_REG_CUSTOM) { handleRegisterCommand(act, intent?.getLongExtra(EX_DELAY, 8000L) ?: 8000L); return START_NOT_STICKY }
        val code = intent?.getIntExtra(EX_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (intent == null) null else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(EX_DATA, Intent::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(EX_DATA)
        if (code != Activity.RESULT_OK || data == null) { startFg("許可データなし"); CaptureStateHolder.markError("許可データなし"); stopSelf(); return START_NOT_STICKY }
        startFg("星の翼 場面認識中"); releaseAll(); released = false; lastDisp = Int.MIN_VALUE; cnt = 0; lastMemMs = 0L; recognizer.reset()
        try {
            val t = HandlerThread("ScreenCaptureThread").apply { start() }; ht = t; ch = Handler(t.looper)
            val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            if (p == null) { CaptureStateHolder.markError("MediaProjection取得失敗"); releaseAll(); stopSelf(); return START_NOT_STICKY }
            proj = p; p.registerCallback(projCb, mh); getSystemService(DisplayManager::class.java).registerDisplayListener(dispCb, mh)
            CaptureStateHolder.markStarted(); setupDisplay(p)
        } catch (e: Exception) { DiagLogger.saveException(applicationContext, "CAP_START", e); CaptureStateHolder.markError("開始エラー:${e.message}"); releaseAll(); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent: Intent?) {
        DiagLogger.logEvent(applicationContext, "CAP", "タスクキル検知で終了")
        CaptureStateHolder.markStoppedByUser()
        BgmPlaybackService.stop(applicationContext)
        releaseAll(); stopSelf()
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        DiagLogger.logEvent(applicationContext, "CAP", "onDestroy")
        if (!released && CaptureStateHolder.state.value.status == CaptureStatus.RUNNING) { CaptureStateHolder.markStoppedByUser(); BgmPlaybackService.stopIfAuto(applicationContext) }
        releaseAll(); super.onDestroy()
    }
    override fun onBind(i: Intent?): IBinder? = null

    private fun onScene(sc: DebugScene) {
        if (!BgmSettingsStore.ensureLoaded(applicationContext).autoSwitchEnabled) return
        when (sc) {
            DebugScene.LOBBY -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.LOBBY)
            DebugScene.CUSTOM_ROOM -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.CUSTOM_ROOM)
            DebugScene.BAN_PICK -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.BAN_PICK)
            DebugScene.VS -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.VS)
            DebugScene.BATTLE -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.BATTLE)
            DebugScene.TRAINING -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.TRAINING)
            DebugScene.VICTORY -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.VICTORY)
            DebugScene.DEFEAT -> BgmPlaybackService.autoSwitchToScene(applicationContext, GameScene.DEFEAT)
            DebugScene.LOADING, DebugScene.GUIDE_VIDEO, DebugScene.RESULT_HOLD, DebugScene.OUT_OF_GAME ->
                BgmPlaybackService.autoSilence(applicationContext)
            DebugScene.UNCERTAIN -> Unit
        }
    }

    /** 登録の依頼を受ける。通知ボタン・デバッグ画面のどちらから呼ばれても適切に案内する */
    private fun handleRegisterCommand(act: String?, delayMs: Long) {
        val scene = if (act == A_REG_CUSTOM) DebugScene.CUSTOM_ROOM else DebugScene.LOBBY
        if (released || proj == null || CaptureStateHolder.state.value.status != CaptureStatus.RUNNING) {
            showToast("画面取得が動いていません。アプリで「画面取得を開始」してから登録してください")
            if (proj == null) stopSelf()
            return
        }
        recognizer.requestRegister(scene, delayMs)
        val guide = if (delayMs >= 9500L) "星の翼へ切り替えて、その画面を出したまま待ってください" else "通知を閉じて、その画面を出したまま待ってください"
        showToast("${delayMs / 1000}秒後に「${scene.label}」として登録します。$guide")
    }

    private fun showToast(msg: String) { mh.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() } }

    private fun startFg(t: String) {
        val ft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val sp = PendingIntent.getService(this, 1, Intent(this, ScreenCaptureService::class.java).apply { action = A_STOP }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val rl = PendingIntent.getService(this, 2, Intent(this, ScreenCaptureService::class.java).apply { action = A_REG_LOBBY; putExtra(EX_DELAY, 8000L) }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val rc = PendingIntent.getService(this, 3, Intent(this, ScreenCaptureService::class.java).apply { action = A_REG_CUSTOM; putExtra(EX_DELAY, 8000L) }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CH).setContentTitle("星の翼 画面取得").setContentText(t).setSmallIcon(android.R.drawable.ic_menu_camera).setContentIntent(pi).setOngoing(true).addAction(0, "ロビー登録", rl).addAction(0, "カスタム登録", rc).addAction(0, "停止", sp).build()
        ServiceCompat.startForeground(this, NID, n, ft)
    }
    private fun setupDisplay(p: MediaProjection) = synchronized(lock) {
        val (w, h, dpi) = dims(); curW = w; curH = h
        val r = mkReader(w, h); reader = r
        vdisp = p.createVirtualDisplay("HoshinoBgmCapture", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, ch)
        DiagLogger.logEvent(applicationContext, "CAP", "VirtualDisplay作成 ${w}x${h}")
    }
    private fun reconfig(id: Int) {
        try { synchronized(lock) {
            if (released) return; val d = vdisp ?: return; val (nw, nh, ndpi) = dims(); if (nw == curW && nh == curH) return
            DiagLogger.logEvent(applicationContext, "CAP", "reconfigure(id=$id) ${curW}x${curH}->${nw}x${nh}")
            val old = reader; old?.setOnImageAvailableListener(null, null); val nr = mkReader(nw, nh); curW = nw; curH = nh; reader = nr
            d.resize(nw, nh, ndpi); d.setSurface(nr.surface); old?.close()
        } } catch (e: Exception) { DiagLogger.saveException(applicationContext, "CAP_RECONFIG", e); CaptureStateHolder.markError("再構成エラー:${e.message}"); mh.post { releaseAll(); stopSelf() } }
    }
    private fun mkReader(w: Int, h: Int) = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).apply { setOnImageAvailableListener({ r -> onImg(r) }, ch) }
    private fun onImg(r: ImageReader) {
        synchronized(lock) {
            if (released || r !== reader) return; val img = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
            try {
                val now = System.currentTimeMillis(); if (now - lastMs < INTERVAL_MS) return; lastMs = now
                val w = img.width; val h = img.height; val pl = img.planes[0]; val pad = pl.rowStride - pl.pixelStride * w
                val out = getReuse(w, h)
                if (pad <= 0) out.copyPixelsFromBuffer(pl.buffer) else { val pb = getPad(w + pad / pl.pixelStride, h); pb.copyPixelsFromBuffer(pl.buffer); Canvas(out).drawBitmap(pb, Rect(0, 0, w, h), Rect(0, 0, w, h), null) }
                val luma = calcLuma(out)
                if (cnt % 15 == 0 && cnt <= 150) {
                    val pts = intArrayOf(
                        out.width / 8, out.height / 8,
                        out.width * 7 / 8, out.height / 8,
                        out.width / 2, out.height / 2,
                        out.width / 8, out.height * 7 / 8,
                        out.width * 7 / 8, out.height * 7 / 8
                    )
                    val sb = StringBuilder("frame#$cnt ${out.width}x${out.height} luma=${luma.toInt()}")
                    var i = 0
                    while (i < pts.size) {
                        sb.append(" ").append("%06X".format(out.getPixel(pts[i], pts[i + 1]) and 0xFFFFFF))
                        i += 2
                    }
                    DiagLogger.logEvent(applicationContext, "CAP", sb.toString())
                }
                recognizer.analyze(applicationContext, out, luma)
                if (cnt++ % 15 == 0) CaptureStateHolder.updateFrame(out.copy(Bitmap.Config.ARGB_8888, false), luma, w > h)
                if (now - lastMemMs >= 30_000L) { lastMemMs = now; val mi = ActivityManager.MemoryInfo(); getSystemService(ActivityManager::class.java).getMemoryInfo(mi); DiagLogger.logEvent(applicationContext, "MEM", "avail=${mi.availMem / (1024 * 1024)}MB low=${mi.lowMemory}") }
            } catch (e: Exception) { DiagLogger.saveException(applicationContext, "CAP_IMAGE", e); CaptureStateHolder.markError("画像エラー:${e.message}"); mh.post { releaseAll(); stopSelf() } } finally { img.close() }
        }
    }
    private fun getReuse(w: Int, h: Int): Bitmap { val c = reuseBmp; if (c != null && c.width == w && c.height == h && !c.isRecycled) return c; c?.recycle(); return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { reuseBmp = it } }
    private fun getPad(w: Int, h: Int): Bitmap { val c = padBmp; if (c != null && c.width == w && c.height == h && !c.isRecycled) return c; c?.recycle(); return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { padBmp = it } }
    private fun calcLuma(b: Bitmap): Float { val sx = (b.width / 24).coerceAtLeast(1); val sy = (b.height / 12).coerceAtLeast(1); var s = 0.0; var n = 0; var y = 0; while (y < b.height) { var x = 0; while (x < b.width) { val c = b.getPixel(x, y); s += 0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF); n++; x += sx }; y += sy }; return if (n > 0) (s / n).toFloat() else 0f }
    private fun dims(): Triple<Int, Int, Int> {
        val dpi = resources.displayMetrics.densityDpi; val rw: Int; val rh: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) { val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds; rw = b.width().coerceAtLeast(1); rh = b.height().coerceAtLeast(1) }
        else { val dm = DisplayMetrics(); @Suppress("DEPRECATION") (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm); rw = dm.widthPixels.coerceAtLeast(1); rh = dm.heightPixels.coerceAtLeast(1) }
        val sc = LONG_EDGE.toFloat() / maxOf(rw, rh).toFloat(); return Triple((rw * sc).toInt().coerceAtLeast(64), (rh * sc).toInt().coerceAtLeast(64), dpi)
    }
    private fun releaseAll() {
        released = true; try { getSystemService(DisplayManager::class.java).unregisterDisplayListener(dispCb) } catch (_: Exception) {}
        synchronized(lock) { try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}; try { vdisp?.release() } catch (_: Exception) {}; vdisp = null; try { reader?.close() } catch (_: Exception) {}; reader = null; try { reuseBmp?.recycle() } catch (_: Exception) {}; reuseBmp = null; try { padBmp?.recycle() } catch (_: Exception) {}; padBmp = null }
        try { proj?.unregisterCallback(projCb); proj?.stop() } catch (_: Exception) {}; proj = null; try { ht?.quitSafely() } catch (_: Exception) {}; ht = null; ch = null
    }
}
// === END_OF_FILE ===
