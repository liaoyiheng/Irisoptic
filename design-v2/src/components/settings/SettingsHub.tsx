import { useState, type ReactNode } from 'react';
import {
  Activity, ArrowUpCircle, Check, Database, Download, ExternalLink,
  HardDrive, Layers, Package, Palette, Play, Plus, RefreshCw,
  ShieldAlert, Sliders, Trash2,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type {
  AccentId, GlassMode, PlayerEngine, PlayerPreferences, RecommendSource, ThemeMode,
} from '../../types/iris';
import { PanAccountsSection } from './PanAccountsSection';

interface SettingsHubProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

type SettingsGroupId = 'general' | 'repos' | 'pans' | 'playback' | 'backup' | 'diagnostics';
type BooleanPrefKey =
  | 'preferSoftwareDecode' | 'autoPipBackground' | 'autoFailover'
  | 'danmakuDefaultOn' | 'nativeHdrDesktop';

const GROUPS: Array<{ id: SettingsGroupId; label: string; icon: typeof Palette }> = [
  { id: 'general', label: '常规与外观', icon: Palette },
  { id: 'repos', label: '多仓与源包', icon: Layers },
  { id: 'pans', label: '账号与网盘', icon: HardDrive },
  { id: 'playback', label: '播放与解码', icon: Play },
  { id: 'backup', label: '数据与备份', icon: Database },
  { id: 'diagnostics', label: '诊断与更新', icon: Activity },
];

const PLAYBACK_TOGGLES: Array<{ key: BooleanPrefKey; title: string; desc: string }> = [
  { key: 'preferSoftwareDecode', title: '软件解码优先', desc: '当高码率 HEVC 10bit 或老旧 GPU 出现硬解异常时，优先交由多核软解。' },
  { key: 'autoPipBackground', title: '后台自动画中画 (PiP)', desc: '切出播放器或返回片库浏览时，自动保持迷你玻璃浮窗悬浮续播。' },
  { key: 'autoFailover', title: '线路故障自动换线', desc: '检测到分片超时或握手失败时，自动无缝切换同影片的可用备用线路。' },
  { key: 'danmakuDefaultOn', title: '默认开启实时弹幕', desc: '进入正片播放时自动加载匹配弹幕流并应用默认透明度与密度。' },
  { key: 'nativeHdrDesktop', title: '桌面原生 HDR 直通输出', desc: '在支持 HDR10 与广色域的桌面显示器上启用 D3D11 原生高动态范围输出。' },
];

const SUBTLE_CHIP = {
  backgroundColor: 'var(--subtle)',
  color: 'var(--fg-1)',
  border: '1px solid var(--hairline)',
} as const;

function SettingRow({
  title, description, control, last = false,
}: { title: string; description?: string; control: ReactNode; last?: boolean }) {
  return (
    <div
      className="flex flex-wrap items-center justify-between gap-4 py-4"
      style={{ borderBottom: last ? 'none' : '1px solid var(--hairline)' }}
    >
      <div className="flex min-w-[220px] flex-1 flex-col gap-1">
        <span className="text-[15px] font-medium" style={{ color: 'var(--fg-1)' }}>{title}</span>
        {description && <span className="text-[13px] leading-relaxed" style={{ color: 'var(--fg-2)' }}>{description}</span>}
      </div>
      <div className="flex shrink-0 flex-wrap items-center gap-2">{control}</div>
    </div>
  );
}

function GlassSwitch({ checked, onToggle, label, isTv }: {
  checked: boolean; onToggle: () => void; label: string; isTv: boolean;
}) {
  return (
    <button
      type="button" role="switch" aria-checked={checked} aria-label={label} onClick={onToggle}
      className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} relative inline-flex h-7 w-12 shrink-0 items-center rounded-full p-0.5 transition-colors`}
      style={{ backgroundColor: checked ? 'var(--accent)' : 'var(--sel-pill)', border: '1px solid var(--hairline)' }}
    >
      <span
        className="inline-block h-5.5 w-5.5 rounded-full bg-white shadow-sm transition-transform"
        style={{ transform: checked ? 'translateX(20px)' : 'translateX(0px)' }}
      />
    </button>
  );
}

function SegmentControl<T extends string>({ value, options, onChange, isTv }: {
  value: T; options: Array<{ id: T; label: string; dotColor?: string }>; onChange: (next: T) => void; isTv: boolean;
}) {
  return (
    <div className="inline-flex flex-wrap items-center gap-1 rounded-full p-1" style={{ backgroundColor: 'var(--subtle)', border: '1px solid var(--hairline)' }}>
      {options.map((opt) => {
        const active = value === opt.id;
        return (
          <button
            key={opt.id} type="button" onClick={() => onChange(opt.id)}
            className={`lg-press ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors`}
            style={{ backgroundColor: active ? 'var(--sel-pill)' : 'transparent', color: active ? 'var(--fg-1)' : 'var(--fg-2)' }}
          >
            {opt.dotColor && <span className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: opt.dotColor }} />}
            <span>{opt.label}</span>
          </button>
        );
      })}
    </div>
  );
}

export function SettingsHub({ store, mode }: SettingsHubProps) {
  const [activeGroup, setActiveGroup] = useState<SettingsGroupId>('general');
  const [packUrlInput, setPackUrlInput] = useState('');
  const [confirmClearHistory, setConfirmClearHistory] = useState(false);

  const isTv = mode === 'tv';
  const isCompactTabs =
    mode === 'phone' || store.platform === 'tablet-port' ||
    store.platform === 'phone-port' || store.platform === 'phone-land';
  const focusCls = isTv ? 'lg-tv-focusable' : '';

  const activeRepo = store.repos.find((r) => r.id === store.activeRepoId) ?? store.repos[0];
  const activeSite = store.sites.find((s) => s.active) ?? store.sites[0];
  const prefs = store.playerPrefs;

  const handleInstallPack = () => {
    const raw = packUrlInput.trim();
    if (!raw) {
      store.installSourcePack('社区扩展解析包');
      return;
    }
    store.installSourcePack(raw.split('/').pop()?.replace(/\.(json|zip|js)$/i, '') || raw);
    setPackUrlInput('');
  };

  const togglePref = (key: keyof PlayerPreferences) => {
    store.updatePlayerPrefs({ [key]: !prefs[key] } as Partial<PlayerPreferences>);
  };

  const renderGeneral = () => (
    <div className="flex flex-col">
      <SettingRow
        title="外观主题"
        description="切换深邃影院暗色或日间通透浅色外观，详情页与全屏播放自动保持沉浸暗场。"
        control={<SegmentControl<ThemeMode> value={store.theme} isTv={isTv} onChange={store.setTheme} options={[{ id: 'dark', label: '深色影院' }, { id: 'light', label: '浅色通透' }]} />}
      />
      <SettingRow
        title="液态玻璃材质"
        description="Clear 模式透出底层海报错落光影；Tinted 模式提升磨砂浓度与文本对比度。"
        control={<SegmentControl<GlassMode> value={store.glassMode} isTv={isTv} onChange={store.setGlassMode} options={[{ id: 'clear', label: 'Clear 通透' }, { id: 'tinted', label: 'Tinted 高对比' }]} />}
      />
      <SettingRow
        title="品牌强调色"
        description="同步作用于焦点边框、播放进度条、主操作胶囊与状态指示器。"
        control={<SegmentControl<AccentId> value={store.accent} isTv={isTv} onChange={store.setAccent} options={[{ id: 'crimson', label: '绯红', dotColor: '#fa233b' }, { id: 'prism', label: '棱镜蓝', dotColor: '#0a84ff' }, { id: 'aurora', label: '极光青', dotColor: '#00b8a9' }]} />}
      />
      <SettingRow
        title="首页推荐源"
        description="决定首页精选瀑布流与榜单内容的数据来源。"
        control={<SegmentControl<RecommendSource> value={store.recommendSource} isTv={isTv} onChange={store.setRecommendSource} options={[{ id: 'douban', label: '豆瓣默认' }, { id: 'site', label: '当前站点' }, { id: 'off', label: '关闭推荐' }]} />}
      />
      <SettingRow
        title="无痕播放模式"
        description="开启后本次点播与续播进度不再写入本地观影记录，适合临时访客观影。"
        last
        control={<GlassSwitch checked={store.incognitoMode} onToggle={store.toggleIncognitoMode} label="无痕播放模式" isTv={isTv} />}
      />
    </div>
  );

  const renderRepos = () => (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-4 pb-5" style={{ borderBottom: '1px solid var(--hairline)' }}>
        <div className="flex flex-col gap-1">
          <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>当前多仓与主站路由</span>
          <div className="flex flex-wrap items-center gap-3 text-[13px]" style={{ color: 'var(--fg-2)' }}>
            <span>当前仓库：{activeRepo?.name}</span>
            <span>主站：{activeSite?.name}</span>
            <span className="tabular-nums" style={{ color: 'var(--fg-3)' }}>{activeRepo?.siteCount ?? 0} 站源 · {activeRepo?.latencyMs ?? 0} ms</span>
          </div>
        </div>
        <button
          type="button" onClick={() => store.setRepoModalOpen(true)}
          className={`lg-press ${focusCls} inline-flex items-center gap-2 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors`}
          style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
        >
          <Sliders size={14} /><span>管理多仓与站源测速</span><ExternalLink size={13} />
        </button>
      </div>

      <div className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Package size={16} style={{ color: 'var(--accent)' }} />
            <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>SourcePack 源包热更新</span>
          </div>
          <span className="tabular-nums text-[13px]" style={{ color: 'var(--fg-3)' }}>已安装 {store.sourcePacks.length} 个扩展包</span>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <input
            type="text" value={packUrlInput} onChange={(e) => setPackUrlInput(e.target.value)}
            placeholder="输入新源包订阅 URL（如 https://mirror.irisoptic.org/pack/uhd.json）"
            className="min-w-[240px] flex-1 rounded-[10px] px-3.5 py-2 text-[14px] outline-none transition-colors"
            style={SUBTLE_CHIP}
          />
          <button
            type="button" onClick={handleInstallPack}
            className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-medium transition-colors`}
            style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}
          >
            <Plus size={14} /><span>安装源包</span>
          </button>
        </div>

        <div className="mt-1 flex flex-col">
          {store.sourcePacks.map((pack, idx) => {
            const hasUpdate = pack.status === 'update-available';
            const isUpdating = pack.status === 'updating';
            return (
              <div
                key={pack.id}
                className="flex flex-wrap items-center justify-between gap-3 py-3.5"
                style={{ borderBottom: idx === store.sourcePacks.length - 1 ? 'none' : '1px solid var(--hairline)' }}
              >
                <div className="flex flex-col gap-1">
                  <div className="flex flex-wrap items-center gap-2.5">
                    <span className="text-[15px] font-medium" style={{ color: 'var(--fg-1)' }}>{pack.name}</span>
                    <span className="tabular-nums rounded-full px-2.5 py-0.5 text-[13px]" style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}>v{pack.version}</span>
                    <span
                      className="rounded-full px-2.5 py-0.5 text-[13px] font-medium"
                      style={{
                        backgroundColor: hasUpdate ? 'var(--warn-soft)' : isUpdating ? 'var(--info-soft)' : 'var(--ok-soft)',
                        color: hasUpdate ? 'var(--warn)' : isUpdating ? 'var(--info)' : 'var(--ok)',
                      }}
                    >
                      {hasUpdate ? `可热更新至 v${pack.latestVersion}` : isUpdating ? '正在热更新' : '已是最新'}
                    </span>
                  </div>
                  <span className="tabular-nums text-[13px]" style={{ color: 'var(--fg-3)' }}>包含 {pack.sitesCount} 个解析站源 · 更新于 {pack.updatedAt}</span>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button" onClick={() => store.updateSourcePack(pack.id)} disabled={isUpdating}
                    className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors disabled:opacity-50`}
                    style={hasUpdate ? { backgroundColor: 'var(--accent)', color: '#ffffff' } : SUBTLE_CHIP}
                  >
                    <RefreshCw size={13} className={isUpdating ? 'animate-spin' : undefined} />
                    <span>{hasUpdate ? '一键热更新' : '检查更新'}</span>
                  </button>
                  <button
                    type="button" onClick={() => store.uninstallSourcePack(pack.id)}
                    className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors`}
                    style={{ backgroundColor: 'var(--err-soft)', color: 'var(--err)' }}
                  >
                    <Trash2 size={13} /><span>卸载</span>
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );

  const renderPlayback = () => (
    <div className="flex flex-col">
      <SettingRow
        title="默认播放内核"
        description="桌面端推荐 libmpv 以获得杜比视界映射与精确字幕渲染；TV 与移动端推荐 ExoPlayer Media3。"
        control={<SegmentControl<PlayerEngine> value={prefs.engine} isTv={isTv} onChange={(engine) => store.updatePlayerPrefs({ engine })} options={[{ id: 'libmpv', label: 'libmpv' }, { id: 'exoplayer', label: 'ExoPlayer' }]} />}
      />
      <SettingRow
        title="自动跳过片头片尾"
        description={`当前片头 ${prefs.introSec} 秒 / 片尾 ${prefs.outroSec} 秒，支持播放页内实时打点校准。`}
        control={
          <div className="flex items-center gap-2.5">
            <button type="button" onClick={store.resetIntroOutro} className={`lg-press ${focusCls} rounded-full px-3 py-1.5 text-[13px] transition-colors`} style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)', border: '1px solid var(--hairline)' }}>
              重置区间
            </button>
            <GlassSwitch checked={prefs.autoSkipIntroOutro} onToggle={() => togglePref('autoSkipIntroOutro')} label="自动跳过片头片尾" isTv={isTv} />
          </div>
        }
      />
      {PLAYBACK_TOGGLES.map((item, idx) => (
        <SettingRow
          key={item.key} title={item.title} description={item.desc} last={idx === PLAYBACK_TOGGLES.length - 1}
          control={<GlassSwitch checked={prefs[item.key]} onToggle={() => togglePref(item.key)} label={item.title} isTv={isTv} />}
        />
      ))}
    </div>
  );

  const renderBackup = () => (
    <div className="flex flex-col">
      <SettingRow
        title="脱敏 JSON 备份与恢复"
        description="导出外观设置、多仓配置、片单收藏、观影记录与局域网挂载点。自动剥离全部网盘私人 Token 与 Cookie。"
        control={
          <button type="button" onClick={() => store.setBackupModalOpen(true)} className={`lg-press ${focusCls} inline-flex items-center gap-2 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors`} style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}>
            <Database size={14} /><span>打开备份与恢复面板</span>
          </button>
        }
      />
      <SettingRow
        title="本地观影记录"
        description={`当前已记录 ${store.history.length} 部作品的播放断点，清空后不会影响已收藏片单。`}
        last
        control={confirmClearHistory ? (
          <div className="flex items-center gap-2">
            <button type="button" onClick={() => setConfirmClearHistory(false)} className="lg-press rounded-full px-3 py-1.5 text-[13px] transition-colors" style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}>取消</button>
            <button type="button" onClick={() => { store.clearHistory(); setConfirmClearHistory(false); }} className="lg-press rounded-full px-3.5 py-1.5 text-[13px] font-semibold transition-colors" style={{ backgroundColor: 'var(--err)', color: '#ffffff' }}>
              确认清空 ({store.history.length})
            </button>
          </div>
        ) : (
          <button type="button" onClick={() => setConfirmClearHistory(true)} disabled={store.history.length === 0} className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3.5 py-2 text-[13px] font-medium transition-colors disabled:opacity-45`} style={{ backgroundColor: 'var(--err-soft)', color: 'var(--err)' }}>
            <Trash2 size={14} /><span className="tabular-nums">清空观看历史 ({store.history.length})</span>
          </button>
        )}
      />
    </div>
  );

  const renderDiagnostics = () => {
    const { updateState } = store;
    const diagnostics = [
      { name: 'Rust IrisCore', detail: '并发多仓检索引擎与沙箱路由就绪', status: '运行正常' },
      { name: 'libmpv', detail: '桌面端高精渲染与字幕合成管线', status: prefs.engine === 'libmpv' ? '当前默认内核' : '就绪待命' },
      { name: 'Media3', detail: 'Android / TV 硬件解码与低延迟缓冲内核', status: prefs.engine === 'exoplayer' ? '当前默认内核' : '就绪待命' },
      { name: '原生 HDR D3D11', detail: 'PQ / HLG 元数据直通与色调映射', status: prefs.nativeHdrDesktop ? '直通已开启' : '未启用' },
      { name: 'SMTC', detail: '系统媒体传输控制与锁屏封面同步', status: '已注册通道' },
    ];
    const statusText =
      updateState.status === 'idle' ? '点击检查更新以获取最新发行通道信息'
        : updateState.status === 'checking' ? '正在连接更新镜像...'
          : updateState.status === 'available' ? `发现新版本 v${updateState.latestVersion}`
            : updateState.status === 'downloading' ? `正在下载更新包 (${updateState.progressPct}%)`
              : '安装包已校验就绪';

    return (
      <div className="flex flex-col gap-6">
        <div className="flex flex-wrap items-center justify-between gap-4 pb-5" style={{ borderBottom: '1px solid var(--hairline)' }}>
          <div className="flex flex-col gap-1">
            <div className="flex flex-wrap items-center gap-2.5">
              <span className="text-[16px] font-semibold" style={{ color: 'var(--fg-1)' }}>Irisoptic 客户端</span>
              <span className="tabular-nums rounded-full px-2.5 py-0.5 text-[13px] font-medium" style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-1)' }}>当前 v{updateState.currentVersion}</span>
              <span className="tabular-nums rounded-full px-2.5 py-0.5 text-[13px] font-medium" style={{ backgroundColor: 'var(--info-soft)', color: 'var(--info)' }}>最新 v{updateState.latestVersion}</span>
            </div>
            <span className="tabular-nums text-[13px]" style={{ color: 'var(--fg-2)' }}>更新状态：{statusText}</span>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" onClick={store.checkAppUpdate} disabled={updateState.status === 'checking'} className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3.5 py-2 text-[13px] font-medium transition-colors`} style={SUBTLE_CHIP}>
              <RefreshCw size={14} className={updateState.status === 'checking' ? 'animate-spin' : undefined} /><span>检查更新</span>
            </button>
            <button type="button" onClick={() => { store.downloadAppUpdate(); store.setUpdateModalOpen(true); }} className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors`} style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}>
              <Download size={14} /><span>下载更新</span>
            </button>
            <button type="button" onClick={store.triggerMandatoryUpdatePreview} className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3.5 py-2 text-[13px] font-medium transition-colors`} style={{ backgroundColor: 'var(--warn-soft)', color: 'var(--warn)' }}>
              <ShieldAlert size={14} /><span>预览强制更新弹窗</span>
            </button>
          </div>
        </div>

        <div className="flex flex-col">
          <div className="mb-2 flex items-center gap-2">
            <ArrowUpCircle size={16} style={{ color: 'var(--ok)' }} />
            <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>运行环境诊断</span>
          </div>
          {diagnostics.map((item, idx) => (
            <div key={item.name} className="flex flex-wrap items-center justify-between gap-3 py-3.5" style={{ borderBottom: idx === diagnostics.length - 1 ? 'none' : '1px solid var(--hairline)' }}>
              <div className="flex flex-col gap-0.5">
                <span className="text-[14px] font-semibold" style={{ color: 'var(--fg-1)' }}>{item.name}</span>
                <span className="text-[13px]" style={{ color: 'var(--fg-2)' }}>{item.detail}</span>
              </div>
              <span className="inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-[13px] font-medium" style={{ backgroundColor: 'var(--ok-soft)', color: 'var(--ok)' }}>
                <Check size={13} /><span>{item.status}</span>
              </span>
            </div>
          ))}
        </div>
      </div>
    );
  };

  const currentMeta = GROUPS.find((g) => g.id === activeGroup) ?? GROUPS[0];

  return (
    <div className="flex flex-col gap-5">
      {isCompactTabs && (
        <div className="iris-scroll flex items-center gap-1.5 overflow-x-auto pb-2" style={{ borderBottom: '1px solid var(--hairline)' }}>
          {GROUPS.map((group) => {
            const Icon = group.icon;
            const active = activeGroup === group.id;
            return (
              <button
                key={group.id} type="button" onClick={() => setActiveGroup(group.id)}
                className="lg-press inline-flex shrink-0 items-center gap-1.5 rounded-full px-3.5 py-2 text-[13px] font-medium transition-colors"
                style={{ backgroundColor: active ? 'var(--sel-pill)' : 'transparent', color: active ? 'var(--fg-1)' : 'var(--fg-2)', border: active ? '1px solid var(--hairline)' : '1px solid transparent' }}
              >
                <Icon size={14} style={{ color: active ? 'var(--accent)' : 'var(--fg-3)' }} /><span>{group.label}</span>
              </button>
            );
          })}
        </div>
      )}

      <div className={`flex ${isCompactTabs ? 'flex-col gap-4' : 'items-start gap-8'}`}>
        {!isCompactTabs && (
          <aside className="flex w-[220px] shrink-0 flex-col gap-1 pr-4" style={{ borderRight: '1px solid var(--hairline)' }}>
            {GROUPS.map((group) => {
              const Icon = group.icon;
              const active = activeGroup === group.id;
              return (
                <button
                  key={group.id} type="button" onClick={() => setActiveGroup(group.id)}
                  className={`lg-press ${focusCls} flex items-center gap-2.5 rounded-[12px] px-3.5 py-2.5 text-left text-[14px] font-medium transition-colors`}
                  style={{ backgroundColor: active ? 'var(--sel-pill)' : 'transparent', color: active ? 'var(--fg-1)' : 'var(--fg-2)' }}
                >
                  <Icon size={16} style={{ color: active ? 'var(--accent)' : 'var(--fg-3)' }} /><span>{group.label}</span>
                </button>
              );
            })}
          </aside>
        )}

        <div className="min-w-0 flex-1">
          <div className="mb-3 flex items-center justify-between pb-3" style={{ borderBottom: '1px solid var(--hairline)' }}>
            <h2 className="text-[20px] font-semibold tracking-tight" style={{ color: 'var(--fg-1)' }}>{currentMeta.label}</h2>
          </div>
          {activeGroup === 'general' && renderGeneral()}
          {activeGroup === 'repos' && renderRepos()}
          {activeGroup === 'pans' && <PanAccountsSection store={store} mode={mode} />}
          {activeGroup === 'playback' && renderPlayback()}
          {activeGroup === 'backup' && renderBackup()}
          {activeGroup === 'diagnostics' && renderDiagnostics()}
        </div>
      </div>
    </div>
  );
}
