/**
 * Irisoptic v2 — Unified Playback Session & Cinema Canvas Renderer
 * Shared across VOD, Live Platform, and IPTV TV modes.
 * Features:
 *  - Monotonic requestGen cancellation (rapid channel/room/line flips never leak stale streams)
 *  - Animated 16:9 HTML5 Canvas showing real art-directed frames, optical motion, subtitles
 *    with dark pill protection (tested against bright scenes!), and optional danmaku
 *  - Authentic telemetry rules from docs/player-behavior-proposal.md:
 *      * Never shows fake 0 or hardcoded 1080p during resolving/connecting
 *      * Separates decoded resolution vs quality tier label
 *      * Separates 3-second rolling download speed (KB/s, MB/s) vs media bitrate (Mb/s)
 *      * Hides speed cleanly for official embed players; shows "本地播放" for local files
 *      * Clears old stats on every episode/line/room/channel change
 */

export class PlaybackSession {
  constructor(onStateChange) {
    this.onStateChange = onStateChange;
    this.requestGen = 0;
    this.timer = null;
    this.rafId = null;
    this.canvas = null;
    this.imageCache = new Map();
    this.state = {
      active: false,
      mode: 'vod', // 'vod' | 'live' | 'tv'
      phase: 'idle', // 'idle' | 'resolving' | 'connecting' | 'buffering' | 'playing' | 'paused' | 'ended' | 'error' | 'gesture_required'
      title: '',
      subtitle: '',
      sourceLabel: '',
      lineName: '',
      cover: null,
      brightScene: false,
      isPlaying: false,
      positionSec: 0,
      durationSec: 0,
      bufferSec: 0,
      speedRate: 1.0,
      volume: 78,
      muted: false,
      brightness: 82,
      aspect: '自适应',
      subtitlesOn: true,
      subtitleTrack: '简中 / 双语',
      audioTrack: '国语 · Dolby Atmos',
      qualityPref: '自动 · 4K HDR',
      danmakuOn: false,
      danmakuOpacity: 0.88,
      danmakuFontSize: 19,
      danmakuArea: 0.45,
      danmakuSpeed: 1.0,
      danmakuBlockKeywords: ['剧透', '刷屏'],
      errorMsg: '',
      errorKind: null,
      officialEmbedNoSpeed: false,
      isLocalFile: false,
      seekable: true,
      // Telemetry (null until first media sample arrives after phase === 'playing')
      stats: null,
      meta: null,
    };
  }

  _emit() {
    if (this.onStateChange) this.onStateChange({ ...this.state });
  }

  attachCanvas(canvasEl) {
    this.canvas = canvasEl;
    if (canvasEl && !this.rafId) {
      this._renderLoop();
    }
  }

  detachCanvas() {
    this.canvas = null;
    if (this.rafId) {
      cancelAnimationFrame(this.rafId);
      this.rafId = null;
    }
  }

  _getImage(src) {
    if (!src) return null;
    let rec = this.imageCache.get(src);
    if (!rec) {
      const img = new Image();
      rec = { img, loaded: false };
      img.onload = () => {
        rec.loaded = true;
      };
      img.src = src;
      this.imageCache.set(src, rec);
    }
    return rec.loaded ? rec.img : null;
  }

  /**
   * Starts a new playback target. Cancels any pending resolve/connect immediately.
   */
  load(config, { onFirstFrame, onNaturalEnd, onTick } = {}) {
    const gen = ++this.requestGen;
    this._stopTicker();
    this._callbacks = { onFirstFrame, onNaturalEnd, onTick };

    // Always clear previous stats immediately on switch!
    this.state = {
      ...this.state,
      active: true,
      mode: config.mode || 'vod',
      danmakuOn: config.mode === 'live' ? (config.danmakuOn ?? true) : config.mode === 'tv' ? false : Boolean(this.state.danmakuOn),
      phase: config.requiresGesture ? 'gesture_required' : 'resolving',
      title: config.title || '',
      subtitle: config.subtitle || '',
      sourceLabel: config.sourceLabel || '',
      lineName: config.lineName || '',
      cover: config.cover || null,
      brightScene: Boolean(config.brightScene),
      isPlaying: false,
      positionSec: config.startPosSec || 0,
      durationSec: config.durationSec || 0,
      bufferSec: 0,
      errorMsg: '',
      errorKind: null,
      officialEmbedNoSpeed: Boolean(config.officialEmbedNoSpeed),
      isLocalFile: Boolean(config.isLocalFile),
      seekable: config.seekable !== false && config.streamSpec?.seekable !== false,
      stats: null, // Cleared until actual media samples arrive!
      meta: config.meta || null,
      _streamSpec: config.streamSpec || null,
    };
    this._emit();

    if (config.requiresGesture) {
      return gen;
    }

    // Step 1: Resolving -> Connecting -> Playing (or Error)
    setTimeout(() => {
      if (gen !== this.requestGen) return;
      if (config.failMode) {
        this.state.phase = 'error';
        this.state.isPlaying = false;
        this.state.errorKind = config.failMode;
        this.state.errorMsg =
          config.errorReason ||
          (config.failMode === 'share_expired'
            ? '分享链接已失效或提取码错误，请核对后切换其他线路。'
            : config.failMode === 'quota_full'
            ? '网盘剩余空间不足，已自动清理本应用临时副本后仍无法转存，请先释放云盘空间或换线。'
            : config.failMode === 'channel_error'
            ? '频道流连接超时（504），未覆盖上次成功观看的频道记录。'
            : '当前线路解析失败或源地址不可达，可重试或切换备用线路。');
        this._emit();
        return;
      }
      this.state.phase = 'connecting';
      this._emit();

      setTimeout(() => {
        if (gen !== this.requestGen) return;
        this._enterPlaying(gen);
      }, config.connectMs || 260);
    }, config.resolveMs || 220);

    return gen;
  }

  triggerGesturePlay() {
    if (this.state.phase !== 'gesture_required') return;
    const gen = this.requestGen;
    this.state.phase = 'connecting';
    this._emit();
    setTimeout(() => {
      if (gen !== this.requestGen) return;
      this._enterPlaying(gen);
    }, 240);
  }

  _enterPlaying(gen) {
    if (gen !== this.requestGen) return;
    this.state.phase = 'playing';
    this.state.isPlaying = true;
    this.state.bufferSec = 6.4;
    this._sampleStats();
    this._emit();
    if (this._callbacks?.onFirstFrame) {
      this._callbacks.onFirstFrame(this.state);
    }
    this._startTicker(gen);
  }

  _sampleStats() {
    const spec = this.state._streamSpec || {};
    let downloadSpeedLabel = null;
    if (this.state.isLocalFile) {
      downloadSpeedLabel = '本地播放';
    } else if (!this.state.officialEmbedNoSpeed && Array.isArray(spec.speedRangeKB)) {
      const [lo, hi] = spec.speedRangeKB;
      const kb = lo + Math.random() * (hi - lo);
      downloadSpeedLabel = kb >= 1024 ? `${(kb / 1024).toFixed(1)} MB/s` : `${Math.round(kb)} KB/s`;
    }
    this.state.stats = {
      decodedRes: spec.decodedRes || null,
      qualityTier: spec.qualityTier || null,
      lineName: this.state.lineName,
      downloadSpeedLabel,
      bitrateLabel: spec.bitrateMbps ? `${spec.bitrateMbps.toFixed(1)} Mb/s` : null,
      codec: spec.codec || (this.state.officialEmbedNoSpeed ? '官方内嵌播放器（受限指标）' : 'HEVC / 24fps'),
      audioCodec: spec.audioCodec || 'AAC Stereo',
      hwDecode: spec.hwDecode || (this.state.officialEmbedNoSpeed ? '宿主播放器管理' : '硬解'),
      bufferSec: this.state.bufferSec,
    };
  }

  _startTicker(gen) {
    this._stopTicker();
    this.timer = setInterval(() => {
      if (gen !== this.requestGen) return;
      if (this.state.phase === 'buffering') {
        this.state.bufferSec = Math.min(18, this.state.bufferSec + 1.2);
        this._sampleStats();
        this._emit();
        return;
      }
      if (!this.state.isPlaying || this.state.phase !== 'playing') return;
      if (this.state.mode === 'vod' && this.state.durationSec > 0) {
        this.state.positionSec = Math.min(
          this.state.durationSec,
          this.state.positionSec + 1 * this.state.speedRate
        );
        if (this.state.positionSec >= this.state.durationSec) {
          this.state.phase = 'ended';
          this.state.isPlaying = false;
          this._emit();
          if (this._callbacks?.onNaturalEnd) this._callbacks.onNaturalEnd(this.state);
          return;
        }
      }
      this.state.bufferSec = Math.max(4.5, Math.min(24, this.state.bufferSec + (Math.random() * 1.4 - 0.5)));
      this._sampleStats();
      this._emit();
      if (this._callbacks?.onTick) this._callbacks.onTick(this.state);
    }, 1000);
  }

  _stopTicker() {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  togglePlay() {
    if (this.state.phase === 'gesture_required') {
      this.triggerGesturePlay();
      return;
    }
    if (this.state.phase !== 'playing' && this.state.phase !== 'paused' && this.state.phase !== 'ended') return;
    if (this.state.phase === 'ended') {
      this.state.positionSec = 0;
    }
    this.state.isPlaying = !this.state.isPlaying;
    this.state.phase = this.state.isPlaying ? 'playing' : 'paused';
    this._emit();
  }

  setOsdVisible(visible) {
    this._osdVisible = Boolean(visible);
  }

  seek(sec) {
    if (this.state.mode !== 'vod' || !this.state.durationSec) return false;
    if (this.state.seekable === false) return false;
    this.state.positionSec = Math.max(0, Math.min(this.state.durationSec, sec));
    if (this.state.phase === 'ended') {
      this.state.phase = 'playing';
      this.state.isPlaying = true;
    }
    this._emit();
    return true;
  }

  seekDelta(deltaSec) {
    return this.seek(this.state.positionSec + deltaSec);
  }

  setSpeed(rate) {
    this.state.speedRate = rate;
    this._emit();
  }

  setVolume(v) {
    this.state.volume = Math.max(0, Math.min(100, Math.round(v)));
    if (this.state.volume > 0) this.state.muted = false;
    this._emit();
  }

  toggleMute() {
    this.state.muted = !this.state.muted;
    this._emit();
  }

  setBrightness(b) {
    this.state.brightness = Math.max(15, Math.min(100, Math.round(b)));
    this._emit();
  }

  toggleSubtitles() {
    this.state.subtitlesOn = !this.state.subtitlesOn;
    this._emit();
  }

  toggleDanmaku() {
    this.state.danmakuOn = !this.state.danmakuOn;
    this._emit();
  }

  setAspect(aspect) {
    this.state.aspect = aspect;
    this._emit();
  }

  setAudioTrack(track) {
    this.state.audioTrack = track;
    this._emit();
  }

  setSubtitleTrack(track) {
    this.state.subtitleTrack = track;
    this.state.subtitlesOn = track !== '关闭';
    this._emit();
  }

  setQualityPref(q) {
    this.state.qualityPref = q;
    this._emit();
  }

  setDanmakuOption(key, val) {
    if (key in this.state) {
      this.state[key] = val;
      this._emit();
    }
  }

  simulateBuffering(durationMs = 2400) {
    if (!this.state.active || this.state.phase === 'error') return;
    const gen = this.requestGen;
    this.state.phase = 'buffering';
    this.state.bufferSec = 0.8;
    this._emit();
    setTimeout(() => {
      if (gen !== this.requestGen) return;
      if (this.state.phase === 'buffering') {
        this.state.phase = 'playing';
        this.state.isPlaying = true;
        this.state.bufferSec = 8.2;
        this._emit();
      }
    }, durationMs);
  }

  simulateEndNow() {
    if (this.state.mode !== 'vod' || !this.state.durationSec) return;
    this.state.positionSec = this.state.durationSec;
    this.state.phase = 'ended';
    this.state.isPlaying = false;
    this._emit();
    if (this._callbacks?.onNaturalEnd) this._callbacks.onNaturalEnd(this.state);
  }

  stop() {
    this.requestGen++;
    this._stopTicker();
    this.state.active = false;
    this.state.isPlaying = false;
    this.state.phase = 'idle';
    this.state.stats = null;
    this._emit();
  }

  _renderLoop() {
    let lastDrawTs = 0;
    const draw = (ts) => {
      // Stop immediately when canvas is detached from DOM (eliminates background 60fps waste!)
      if (!this.canvas || !this.canvas.isConnected) {
        this.rafId = null;
        return;
      }
      // Smooth 30fps cap cuts GPU compositing load in half while keeping danmaku & motion fluid
      if (ts - lastDrawTs < 32) {
        this.rafId = requestAnimationFrame(draw);
        return;
      }
      lastDrawTs = ts;

      const ctx = this.canvas.getContext('2d');
      const w = this.canvas.width;
      const h = this.canvas.height;
      const t = ts * 0.001;
      const reduced = document.documentElement.getAttribute('data-reduced-motion') === 'true';

      ctx.fillStyle = '#06080D';
      ctx.fillRect(0, 0, w, h);

      const img = this._getImage(this.state.cover);
      if (img) {
        // Subtle cinema drift when playing (frozen when paused or reduced-motion)
        const drift = this.state.isPlaying && !reduced ? Math.sin(t * 0.35) * 14 : 0;
        const scale = this.state.aspect === '铺满' ? 1.12 : 1.05;
        const ir = img.naturalWidth / Math.max(1, img.naturalHeight);
        const cr = w / h;
        let dw = w * scale;
        let dh = h * scale;
        if (ir > cr) {
          dw = dh * ir;
        } else {
          dh = dw / ir;
        }
        const dx = (w - dw) / 2 + drift;
        const dy = (h - dh) / 2;
        ctx.drawImage(img, dx, dy, dw, dh);
        // Zero-cost brightness overlay instead of expensive per-frame Skia ctx.filter!
        if (this.state.brightness < 100) {
          ctx.fillStyle = `rgba(0,0,0,${((100 - this.state.brightness) / 140).toFixed(2)})`;
          ctx.fillRect(0, 0, w, h);
        } else if (this.state.brightness > 100) {
          ctx.fillStyle = `rgba(255,255,255,${((this.state.brightness - 100) / 260).toFixed(2)})`;
          ctx.fillRect(0, 0, w, h);
        }
      } else {
        // Clean optical gradient stage when cover is missing
        const g = ctx.createLinearGradient(0, 0, w, h);
        g.addColorStop(0, '#0F172A');
        g.addColorStop(0.5, '#1E293B');
        g.addColorStop(1, '#0B1120');
        ctx.fillStyle = g;
        ctx.fillRect(0, 0, w, h);
      }

      // Subtle living scan/wave indicator at top edge so users immediately feel live playback
      if (this.state.phase === 'playing' && !reduced) {
        const sweepX = ((t * 110) % (w + 260)) - 130;
        const grad = ctx.createLinearGradient(sweepX - 110, 0, sweepX + 110, 0);
        grad.addColorStop(0, 'rgba(255,255,255,0)');
        grad.addColorStop(0.5, 'rgba(255,255,255,0.06)');
        grad.addColorStop(1, 'rgba(255,255,255,0)');
        ctx.fillStyle = grad;
        ctx.fillRect(0, 0, w, h);
      }

      // Danmaku stream (customizable tracks, size, opacity, speed & area; NEVER drawn on broadcast IPTV!)
      if (this.state.danmakuOn && this.state.mode !== 'tv' && this.state.phase === 'playing') {
        const liveLines = [
          { text: '666666 这波残局太顶了！', color: '#FFFFFF' },
          { text: '1080p 60帧拉满，一点不卡', color: '#4DE0C5' },
          { text: '主播这个走位离谱哈哈哈哈', color: '#F5C66D' },
          { text: '前排打卡！应用内原位换房太爽了', color: '#FFFFFF' },
          { text: '换华东节点丝滑起飞', color: '#FF85B3' },
          { text: '名场面预警！！', color: '#FFFFFF' },
        ];
        const vodLines = [
          { text: '光学质感太舒服了，暗部细节清晰', color: '#FFFFFF' },
          { text: '这一段的配乐绝了', color: '#F5C66D' },
          { text: '换线秒续播，进度一点没丢', color: '#FFFFFF' },
          { text: '前方高能名场面！', color: '#FF85B3' },
        ];
        const pool = this.state.mode === 'live' ? liveLines : vodLines;
        const fontSize = this.state.danmakuFontSize || 19;
        const opacity = this.state.danmakuOpacity ?? 0.88;
        const speedMul = this.state.danmakuSpeed || 1.0;
        const maxTracks = this.state.danmakuArea <= 0.3 ? 2 : this.state.danmakuArea <= 0.55 ? 4 : 6;
        ctx.save();
        ctx.globalAlpha = opacity;
        ctx.font = `600 ${fontSize}px "PingFang SC", "Microsoft YaHei UI", sans-serif`;
        pool.slice(0, maxTracks).forEach((item, i) => {
          const speed = reduced ? 0 : (76 + (i % 3) * 22) * speedMul;
          const x = reduced ? 72 + i * 160 : w - ((t * speed + i * 260) % (w + 460));
          const y = 78 + i * (fontSize + 15);
          ctx.fillStyle = 'rgba(0,0,0,0.72)';
          ctx.fillText(item.text, x + 1.5, y + 1.5);
          ctx.fillStyle = item.color;
          ctx.fillText(item.text, x, y);
        });
        ctx.restore();
      }

      // Smoothly update subtitle vertical lift every frame so it sits cleanly between center play orbs and floating timeline
      const targetSubLift = this._osdVisible ? Math.round(h * 0.24) : 0;
      if (this._subLift === undefined) this._subLift = targetSubLift;
      else this._subLift = reduced ? targetSubLift : this._subLift + (targetSubLift - this._subLift) * 0.24;

      // High-contrast Subtitle pill (legible even on dazzling bright scenes like drama-sunlit!)
      if (this.state.subtitlesOn && this.state.mode === 'vod' && this.state.phase === 'playing') {
        const subs = this.state.brightScene
          ? [
              '正午海风吹过白色的石灰岩悬崖，字幕依然保持高对比可读。',
              '“我们把灯塔的旧图纸重新铺在阳光下吧。”',
            ]
          : [
              '“每隔七天的涨潮时刻，灯塔棱镜都会折射出二十年前的回声。”',
              '“记录下这组频率——这不是仪表故障。”',
            ];
        const line = subs[Math.floor(this.state.positionSec / 6) % subs.length];
        ctx.font = '600 21px "PingFang SC", "Microsoft YaHei UI", sans-serif';
        const tw = ctx.measureText(line).width;
        const padX = 18;
        const boxW = tw + padX * 2;
        const boxH = 38;
        const bx = (w - boxW) / 2;
        const by = h - 78 - this._subLift;
        ctx.fillStyle = 'rgba(8, 10, 14, 0.78)';
        ctx.beginPath();
        ctx.roundRect(bx, by, boxW, boxH, 10);
        ctx.fill();
        ctx.fillStyle = '#FFFFFF';
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.fillText(line, w / 2, by + boxH / 2 + 1);
        ctx.textAlign = 'left';
      }

      this.rafId = requestAnimationFrame(draw);
    };
    this.rafId = requestAnimationFrame(draw);
  }
}
