import { useMemo, useState } from 'react';
import {
  Cast,
  Check,
  Copy,
  Monitor,
  Power,
  RefreshCw,
  Send,
  Smartphone,
  Speaker,
  Tv,
  Wifi,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { DlnaDevice } from '../../types/iris';

interface ConnectViewProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

const LAN_ENDPOINT = 'http://192.168.31.108:9978';

function buildDeterministicQrMatrix(seedText: string, size = 21): boolean[][] {
  const matrix: boolean[][] = Array.from({ length: size }, () =>
    Array.from({ length: size }, () => false)
  );
  const reserved: boolean[][] = Array.from({ length: size }, () =>
    Array.from({ length: size }, () => false)
  );

  const placeFinder = (top: number, left: number) => {
    for (let r = -1; r <= 7; r++) {
      for (let c = -1; c <= 7; c++) {
        const rr = top + r;
        const cc = left + c;
        if (rr < 0 || rr >= size || cc < 0 || cc >= size) continue;
        reserved[rr][cc] = true;
        if (r === -1 || r === 7 || c === -1 || c === 7) {
          matrix[rr][cc] = false;
        } else if (
          r === 0 ||
          r === 6 ||
          c === 0 ||
          c === 6 ||
          (r >= 2 && r <= 4 && c >= 2 && c <= 4)
        ) {
          matrix[rr][cc] = true;
        } else {
          matrix[rr][cc] = false;
        }
      }
    }
  };

  placeFinder(0, 0);
  placeFinder(0, size - 7);
  placeFinder(size - 7, 0);

  for (let i = 8; i < size - 8; i++) {
    reserved[6][i] = true;
    reserved[i][6] = true;
    matrix[6][i] = i % 2 === 0;
    matrix[i][6] = i % 2 === 0;
  }

  let hash = 2166136261;
  for (let i = 0; i < seedText.length; i++) {
    hash ^= seedText.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }

  for (let r = 0; r < size; r++) {
    for (let c = 0; c < size; c++) {
      if (reserved[r][c]) continue;
      hash ^= (r * 31 + c * 17) & 0xff;
      hash = Math.imul(hash, 16777619);
      matrix[r][c] = ((hash >>> 16) & 1) === 1;
    }
  }
  return matrix;
}

function DeviceKindIcon({ kind }: { kind: DlnaDevice['kind'] }) {
  if (kind === 'tv') return <Tv className="h-5 w-5 text-[var(--fg-1)]" />;
  if (kind === 'desktop') return <Monitor className="h-5 w-5 text-[var(--fg-1)]" />;
  if (kind === 'speaker') return <Speaker className="h-5 w-5 text-[var(--fg-1)]" />;
  return <Smartphone className="h-5 w-5 text-[var(--fg-1)]" />;
}

function deviceKindLabel(kind: DlnaDevice['kind']): string {
  if (kind === 'tv') return '智能电视';
  if (kind === 'desktop') return '桌面客户端';
  if (kind === 'speaker') return '无线音箱';
  return '移动终端';
}

export function ConnectView({ store, mode }: ConnectViewProps) {
  const {
    lanRunning,
    toggleLanServer,
    dlnaDevices,
    castToDevice,
    playerSession,
    catalog,
    notify,
  } = store;

  const [copied, setCopied] = useState(false);
  const [scanning, setScanning] = useState(false);
  const [remoteInput, setRemoteInput] = useState('');

  const qrMatrix = useMemo(() => buildDeterministicQrMatrix(LAN_ENDPOINT, 21), []);

  const currentMediaTitle =
    playerSession?.title ?? catalog[0]?.title ?? '精选 4K 片源';

  const onlineCount = useMemo(
    () => dlnaDevices.filter((d) => d.status !== 'offline').length,
    [dlnaDevices]
  );

  const handleCopyEndpoint = async () => {
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(LAN_ENDPOINT);
      }
    } catch {
      // Clipboard API may be unavailable in restricted previews
    }
    setCopied(true);
    notify(`已复制局域网服务地址 ${LAN_ENDPOINT}`);
    window.setTimeout(() => setCopied(false), 1800);
  };

  const handleScanDevices = () => {
    if (scanning) return;
    setScanning(true);
    window.setTimeout(() => {
      setScanning(false);
      notify(`局域网发现 ${onlineCount} 台在线 DLNA 接收终端`);
    }, 450);
  };

  const handlePushRemoteInput = (e: React.FormEvent) => {
    e.preventDefault();
    const val = remoteInput.trim();
    if (!val) {
      notify('请输入需要推送的片源链接或搜索关键词');
      return;
    }
    notify(`已通过局域网遥控通道接收指令「${val}」`);
    setRemoteInput('');
  };

  const isPhone = mode === 'phone';
  const isTv = mode === 'tv';

  return (
    <section className="w-full">
      <div
        className={
          isPhone
            ? 'grid grid-cols-1 gap-5'
            : 'grid grid-cols-1 lg:grid-cols-12 gap-5 items-start'
        }
      >
        {/* Left / Top: LAN Push & Remote Service Panel */}
        <div
          className={`${isPhone ? '' : 'lg:col-span-5'} lg-surface rounded-[var(--radius-card)] overflow-hidden divide-y divide-[var(--hairline)]`}
        >
          <div className="p-4 flex items-center justify-between gap-3">
            <div className="flex items-center gap-3 min-w-0">
              <div className="flex h-10 w-10 items-center justify-center rounded-[var(--radius-control)] bg-[var(--subtle)] shrink-0">
                <Wifi
                  className={`h-5 w-5 ${
                    lanRunning ? 'text-[var(--ok)]' : 'text-[var(--fg-3)]'
                  }`}
                />
              </div>
              <div className="min-w-0">
                <h2 className="text-[15px] font-semibold text-[var(--fg-1)] truncate">
                  局域网推送与远程遥控
                </h2>
                <p className="text-[13px] text-[var(--fg-2)]">
                  {lanRunning ? '服务运行中 · 同 Wi-Fi 免配置连接' : '服务已暂停'}
                </p>
              </div>
            </div>

            <button
              type="button"
              onClick={toggleLanServer}
              className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-pill)] px-3.5 py-1.5 text-[13px] font-medium cursor-pointer shrink-0 transition-colors ${
                lanRunning
                  ? 'bg-[var(--ok-soft)] text-[var(--ok)] border border-[var(--hairline)]'
                  : 'bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)]'
              }`}
            >
              <Power className="h-3.5 w-3.5" />
              <span>{lanRunning ? '停止服务' : '开启服务'}</span>
            </button>
          </div>

          {lanRunning ? (
            <>
              <div className="p-5 flex flex-col sm:flex-row items-center gap-5">
                <div className="rounded-[var(--radius-control)] bg-white p-2.5 shrink-0 border border-[var(--hairline)]">
                  <svg
                    width={126}
                    height={126}
                    viewBox="0 0 21 21"
                    shapeRendering="crispEdges"
                    aria-label="局域网扫码推送二维码"
                  >
                    <rect width="21" height="21" fill="#ffffff" />
                    {qrMatrix.map((row, r) =>
                      row.map((cell, c) =>
                        cell ? (
                          <rect
                            key={`${r}-${c}`}
                            x={c}
                            y={r}
                            width={1}
                            height={1}
                            fill="#141416"
                          />
                        ) : null
                      )
                    )}
                  </svg>
                </div>

                <div className="min-w-0 flex-1 space-y-3 text-center sm:text-left">
                  <div className="space-y-1">
                    <div className="text-[13px] text-[var(--fg-3)]">
                      Web 遥控与点播源推送地址
                    </div>
                    <div className="tabular-nums text-[15px] font-semibold text-[var(--fg-1)] break-all">
                      {LAN_ENDPOINT}
                    </div>
                  </div>

                  <p className="text-[13px] text-[var(--fg-2)] leading-relaxed">
                    手机浏览器扫码即可向大屏端发送影片链接、仓库配置或键盘文本。
                  </p>

                  <div className="flex flex-wrap justify-center sm:justify-start gap-2">
                    <button
                      type="button"
                      onClick={handleCopyEndpoint}
                      className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--subtle)] hover:bg-[var(--hover)] px-3 py-1.5 text-[13px] font-medium text-[var(--fg-1)] cursor-pointer transition-colors`}
                    >
                      {copied ? (
                        <Check className="h-3.5 w-3.5 text-[var(--ok)]" />
                      ) : (
                        <Copy className="h-3.5 w-3.5" />
                      )}
                      <span>{copied ? '已复制地址' : '一键复制地址'}</span>
                    </button>
                  </div>
                </div>
              </div>

              <form onSubmit={handlePushRemoteInput} className="p-4 space-y-2.5">
                <div className="text-[13px] text-[var(--fg-2)]">
                  远程输入与点播配置快速推送
                </div>
                <div className="flex items-center gap-2">
                  <input
                    type="text"
                    value={remoteInput}
                    onChange={(e) => setRemoteInput(e.target.value)}
                    placeholder="输入片源 URL / 仓库 JSON / 遥控文本..."
                    className="min-w-0 flex-1 rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--bg-elev)] px-3 py-2 text-[13px] text-[var(--fg-1)] placeholder:text-[var(--fg-3)] outline-none focus:border-[var(--accent)]"
                  />
                  <button
                    type="submit"
                    className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-control)] bg-[var(--sel-pill)] hover:bg-[var(--hover)] border border-[var(--hairline)] px-3.5 py-2 text-[13px] font-medium text-[var(--fg-1)] shrink-0 cursor-pointer transition-colors`}
                  >
                    <Send className="h-3.5 w-3.5" />
                    <span>推送</span>
                  </button>
                </div>
              </form>
            </>
          ) : (
            <div className="p-6 text-center space-y-3">
              <p className="text-[15px] text-[var(--fg-2)]">
                局域网推送与二维码遥控入口当前已关闭
              </p>
              <p className="text-[13px] text-[var(--fg-3)]">
                开启后将监听本地 9978 端口，用于手机扫码输入与多端配置同步。
              </p>
              <button
                type="button"
                onClick={toggleLanServer}
                className="lg-press inline-flex items-center gap-2 rounded-[var(--radius-pill)] bg-[var(--accent)] hover:bg-[var(--accent-hover)] px-4 py-2 text-[13px] font-medium text-white cursor-pointer transition-colors"
              >
                <Power className="h-4 w-4" />
                <span>立即启动局域网服务</span>
              </button>
            </div>
          )}
        </div>

        {/* Right / Bottom: Online DLNA / Cast Devices */}
        <div
          className={`${isPhone ? '' : 'lg:col-span-7'} lg-surface rounded-[var(--radius-card)] overflow-hidden divide-y divide-[var(--hairline)]`}
        >
          <div className="p-4 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="text-[15px] font-semibold text-[var(--fg-1)]">
                在线 DLNA 与多屏投送终端
              </h3>
              <p className="text-[13px] text-[var(--fg-3)] tabular-nums">
                在线 {onlineCount} / {dlnaDevices.length} 台 · 当前待投片源：{currentMediaTitle}
              </p>
            </div>
            <button
              type="button"
              onClick={handleScanDevices}
              className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-pill)] border border-[var(--hairline)] bg-[var(--subtle)] hover:bg-[var(--hover)] px-3 py-1.5 text-[13px] font-medium text-[var(--fg-1)] cursor-pointer transition-colors`}
            >
              <RefreshCw
                className={`h-3.5 w-3.5 ${scanning ? 'animate-spin' : ''}`}
              />
              <span>{scanning ? '扫描中' : '扫描设备'}</span>
            </button>
          </div>

          <div className="divide-y divide-[var(--hairline)]">
            {dlnaDevices.map((device) => {
              const isCasting = device.status === 'casting';
              const isOffline = device.status === 'offline';

              return (
                <div
                  key={device.id}
                  className="p-4 flex flex-wrap items-center justify-between gap-3 hover:bg-[var(--subtle)] transition-colors"
                >
                  <div className="flex items-center gap-3.5 min-w-0">
                    <div className="flex h-10 w-10 items-center justify-center rounded-[var(--radius-control)] bg-[var(--subtle)] border border-[var(--hairline)] shrink-0">
                      <DeviceKindIcon kind={device.kind} />
                    </div>
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="text-[15px] font-medium text-[var(--fg-1)] truncate">
                          {device.name}
                        </span>
                        <span
                          className={`rounded-[var(--radius-control)] px-2 py-0.5 text-[13px] shrink-0 ${
                            isCasting
                              ? 'bg-[var(--ok-soft)] text-[var(--ok)]'
                              : isOffline
                              ? 'bg-[var(--subtle)] text-[var(--fg-3)]'
                              : 'bg-[var(--info-soft)] text-[var(--info)]'
                          }`}
                        >
                          {isCasting ? '投屏中' : isOffline ? '离线' : '待命'}
                        </span>
                      </div>
                      <div className="flex flex-wrap items-center gap-2 text-[13px] text-[var(--fg-3)]">
                        <span>{deviceKindLabel(device.kind)}</span>
                        <span>·</span>
                        <span className="tabular-nums">{device.ip}</span>
                      </div>
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={() => castToDevice(device.id)}
                    className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-pill)] px-3.5 py-1.5 text-[13px] font-medium cursor-pointer shrink-0 transition-colors ${
                      isCasting
                        ? 'bg-[var(--err-soft)] text-[var(--err)] border border-[var(--hairline)]'
                        : isOffline
                        ? 'bg-[var(--subtle)] text-[var(--fg-3)] border border-[var(--hairline)]'
                        : 'bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white'
                    }`}
                  >
                    <Cast className="h-3.5 w-3.5" />
                    <span>{isCasting ? '断开投屏' : '投送当前片源'}</span>
                  </button>
                </div>
              );
            })}
          </div>
        </div>
      </div>
    </section>
  );
}
