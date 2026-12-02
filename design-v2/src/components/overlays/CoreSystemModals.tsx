import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import {
  ArrowUpCircle, Check, CheckCircle2, Compass, Copy, Database, Download,
  Film, Layers, Palette, QrCode, RefreshCw, Search, ShieldAlert, ShieldCheck, Upload, X,
} from 'lucide-react';
import { AnimatePresence, motion } from 'motion/react';
import type { IrisStore } from '../../state/useIrisStore';
import type { NavTab } from '../../types/iris';

interface PaletteAction {
  id: string;
  category: string;
  title: string;
  subtitle: string;
  icon: typeof Compass;
  run: () => void;
}

const NAV_COMMANDS: Array<{ tab: NavTab; label: string; desc: string }> = [
  { tab: 'home', label: '前往 首页', desc: '精选推荐与继续观看' },
  { tab: 'catalog', label: '前往 片库', desc: '全站影视分类索引' },
  { tab: 'live', label: '前往 直播', desc: 'IPTV 频道与自建推流' },
  { tab: 'search', label: '前往 聚合搜索', desc: '多站并发检索流水线' },
  { tab: 'library', label: '前往 片单与挂载', desc: '收藏、本地媒体与 WebDAV' },
  { tab: 'records', label: '前往 观影记录', desc: '断点续播与历史管理' },
  { tab: 'connect', label: '前往 多端互联', desc: '局域网服务与 DLNA 投屏' },
  { tab: 'settings', label: '前往 系统设置', desc: '外观、多仓、网盘与诊断' },
];

function GlassModalShell({
  open, onClose, title, icon, maxWidth = 'max-w-lg', hideClose = false, children,
}: {
  open: boolean; onClose: () => void; title: string; icon: ReactNode;
  maxWidth?: string; hideClose?: boolean; children: ReactNode;
}) {
  return (
    <AnimatePresence>
      {open && (
        <motion.div
          initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} transition={{ duration: 0.16 }}
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          style={{ backgroundColor: 'rgba(0, 0, 0, 0.60)' }}
          onClick={() => { if (!hideClose) onClose(); }}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} exit={{ opacity: 0, scale: 0.97 }}
            transition={{ duration: 0.18 }}
            className={`lg-popover flex max-h-[86vh] w-full ${maxWidth} flex-col overflow-hidden rounded-[18px]`}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between px-5 py-4" style={{ borderBottom: '1px solid var(--hairline)' }}>
              <div className="flex items-center gap-2.5">
                {icon}
                <h3 className="text-[17px] font-semibold" style={{ color: 'var(--fg-1)' }}>{title}</h3>
              </div>
              {!hideClose && (
                <button
                  type="button" onClick={onClose} aria-label={`关闭${title}`}
                  className="lg-press-sm rounded-full p-1.5 transition-colors"
                  style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
                >
                  <X size={16} />
                </button>
              )}
            </div>
            {children}
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

export function CommandPaletteModal({ store }: { store: IrisStore }) {
  const [query, setQuery] = useState('');
  const [activeIndex, setActiveIndex] = useState(0);
  const inputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (!store.commandPaletteOpen) return;
    setQuery('');
    setActiveIndex(0);
    const id = window.setTimeout(() => inputRef.current?.focus(), 40);
    return () => window.clearTimeout(id);
  }, [store.commandPaletteOpen]);

  const allActions = useMemo<PaletteAction[]>(() => {
    const navItems: PaletteAction[] = NAV_COMMANDS.map((item) => ({
      id: `nav-${item.tab}`, category: '页面导航', title: item.label, subtitle: item.desc,
      icon: Compass, run: () => store.setActiveTab(item.tab),
    }));
    const mediaItems: PaletteAction[] = store.catalog.map((t) => ({
      id: `title-${t.id}`, category: '影视作品', title: t.title,
      subtitle: `${t.year} · ${t.category} · ${t.quality} · ${t.siteName}`,
      icon: Film, run: () => store.openDetail(t.id),
    }));
    const repoItems: PaletteAction[] = store.repos.map((r) => ({
      id: `repo-${r.id}`, category: '多仓切换', title: `切换仓库：${r.name}`,
      subtitle: `${r.line} · ${r.siteCount} 站源 · ${r.latencyMs} ms`,
      icon: Layers, run: () => store.selectRepo(r.id),
    }));
    const themeItems: PaletteAction[] = [
      { id: 'act-theme', category: '外观与材质', title: `切换主题为 ${store.theme === 'dark' ? '浅色通透' : '深色影院'}`, subtitle: '立即应用全局主题变量', icon: Palette, run: () => store.setTheme(store.theme === 'dark' ? 'light' : 'dark') },
      { id: 'act-glass', category: '外观与材质', title: `切换液态玻璃为 ${store.glassMode === 'clear' ? 'Tinted 高对比' : 'Clear 通透'}`, subtitle: '实时调整磨砂与折射通透度', icon: Palette, run: () => store.setGlassMode(store.glassMode === 'clear' ? 'tinted' : 'clear') },
      { id: 'act-incognito', category: '外观与材质', title: store.incognitoMode ? '关闭无痕播放模式' : '开启无痕播放模式', subtitle: '控制播放进度是否写入观影记录', icon: ShieldCheck, run: () => store.toggleIncognitoMode() },
    ];
    const panItems: PaletteAction[] = store.panAccounts
      .filter((acc) => acc.supportsQr)
      .map((acc) => ({
        id: `pan-${acc.id}`, category: '网盘扫码', title: `${acc.name} 扫码登录`,
        subtitle: `当前状态：${acc.accountLabel || '未绑定'} · ${acc.lastChecked}`,
        icon: QrCode, run: () => store.startPanQrLogin(acc.id),
      }));
    return [...navItems, ...mediaItems, ...repoItems, ...themeItems, ...panItems];
  }, [store]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return allActions.slice(0, 14);
    return allActions
      .filter((item) => item.title.toLowerCase().includes(q) || item.subtitle.toLowerCase().includes(q) || item.category.toLowerCase().includes(q))
      .slice(0, 16);
  }, [allActions, query]);

  const safeIndex = Math.min(activeIndex, Math.max(0, filtered.length - 1));
  const execute = (item?: PaletteAction) => {
    if (!item) return;
    store.setCommandPaletteOpen(false);
    item.run();
  };

  return (
    <AnimatePresence>
      {store.commandPaletteOpen && (
        <motion.div
          initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} transition={{ duration: 0.16 }}
          className="fixed inset-0 z-50 flex items-start justify-center px-4 pt-[12vh]"
          style={{ backgroundColor: 'rgba(0, 0, 0, 0.56)' }}
          onClick={() => store.setCommandPaletteOpen(false)}
        >
          <motion.div
            initial={{ opacity: 0, y: -12, scale: 0.98 }} animate={{ opacity: 1, y: 0, scale: 1 }} exit={{ opacity: 0, y: -8, scale: 0.98 }}
            transition={{ duration: 0.18 }}
            className="lg-popover w-full max-w-xl overflow-hidden rounded-[18px]"
            onClick={(e) => e.stopPropagation()}
            onKeyDown={(e) => {
              if (e.key === 'Escape') { e.preventDefault(); store.setCommandPaletteOpen(false); }
              else if (e.key === 'ArrowDown') { e.preventDefault(); setActiveIndex((p) => (filtered.length === 0 ? 0 : (p + 1) % filtered.length)); }
              else if (e.key === 'ArrowUp') { e.preventDefault(); setActiveIndex((p) => (filtered.length === 0 ? 0 : (p - 1 + filtered.length) % filtered.length)); }
              else if (e.key === 'Enter') { e.preventDefault(); execute(filtered[safeIndex]); }
            }}
          >
            <div className="flex items-center gap-3 px-4 py-3.5" style={{ borderBottom: '1px solid var(--hairline)' }}>
              <Search size={18} style={{ color: 'var(--fg-3)' }} />
              <input
                ref={inputRef} type="text" value={query}
                onChange={(e) => { setQuery(e.target.value); setActiveIndex(0); }}
                placeholder="输入片名、页面、多仓、主题或网盘名称..."
                className="flex-1 bg-transparent text-[15px] outline-none" style={{ color: 'var(--fg-1)' }}
              />
              <span className="tabular-nums rounded-md px-2 py-0.5 text-[13px]" style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-3)' }}>ESC</span>
            </div>

            <div className="iris-scroll max-h-[54vh] overflow-y-auto px-2 py-2">
              {filtered.length === 0 ? (
                <div className="py-10 text-center text-[14px]" style={{ color: 'var(--fg-3)' }}>未找到匹配的指令或影视作品</div>
              ) : filtered.map((item, idx) => {
                const Icon = item.icon;
                const active = idx === safeIndex;
                return (
                  <button
                    key={item.id} type="button" onMouseEnter={() => setActiveIndex(idx)} onClick={() => execute(item)}
                    className="flex w-full items-center justify-between gap-3 rounded-[12px] px-3 py-2.5 text-left transition-colors"
                    style={{ backgroundColor: active ? 'var(--sel-pill)' : 'transparent' }}
                  >
                    <div className="flex min-w-0 items-center gap-3">
                      <Icon size={16} className="shrink-0" style={{ color: active ? 'var(--accent)' : 'var(--fg-3)' }} />
                      <div className="flex min-w-0 flex-col">
                        <span className="truncate text-[14px] font-medium" style={{ color: 'var(--fg-1)' }}>{item.title}</span>
                        <span className="tabular-nums truncate text-[13px]" style={{ color: 'var(--fg-2)' }}>{item.subtitle}</span>
                      </div>
                    </div>
                    <span className="shrink-0 rounded-full px-2.5 py-0.5 text-[13px]" style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-3)' }}>
                      {item.category}
                    </span>
                  </button>
                );
              })}
            </div>

            <div className="flex items-center justify-between px-4 py-2.5 text-[13px]" style={{ borderTop: '1px solid var(--hairline)', color: 'var(--fg-3)' }}>
              <span>方向键 ↑↓ 选择 · Enter 立即执行</span>
              <span className="tabular-nums">共 {filtered.length} 条匹配</span>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

export function BackupRestoreModal({ store }: { store: IrisStore }) {
  const [restoreInput, setRestoreInput] = useState('');
  const [restoreStatus, setRestoreStatus] = useState<{ ok: boolean; msg: string } | null>(null);
  const [copied, setCopied] = useState(false);

  const sanitizedJson = useMemo(
    () => (store.backupModalOpen ? store.exportSanitizedBackup() : ''),
    [store, store.backupModalOpen],
  );

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(sanitizedJson);
      setCopied(true);
      store.notify('已复制脱敏备份 JSON 到剪贴板');
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      store.notify('当前环境不支持自动写入剪贴板，请手动全选复制');
    }
  };

  const handleRestore = () => {
    const res = store.restoreBackupJson(restoreInput);
    setRestoreStatus({ ok: res.ok, msg: res.message });
    if (res.ok) {
      window.setTimeout(() => {
        store.setBackupModalOpen(false);
        setRestoreStatus(null);
      }, 650);
    }
  };

  return (
    <GlassModalShell
      open={store.backupModalOpen}
      onClose={() => store.setBackupModalOpen(false)}
      title="脱敏 JSON 备份与恢复"
      maxWidth="max-w-2xl"
      icon={<Database size={18} style={{ color: 'var(--accent)' }} />}
    >
      <div className="iris-scroll flex flex-col gap-5 overflow-y-auto px-5 py-4">
        <div className="flex items-start gap-2.5 rounded-[12px] px-3.5 py-2.5" style={{ backgroundColor: 'var(--ok-soft)', color: 'var(--ok)' }}>
          <ShieldCheck size={17} className="mt-0.5 shrink-0" />
          <span className="text-[13px] font-medium leading-relaxed">
            已自动排除全部私人网盘凭据（Token / Cookie），导出内容仅保留多仓配置、播放偏好、收藏与观影记录。
          </span>
        </div>

        <div className="flex flex-col gap-2">
          <div className="flex items-center justify-between">
            <span className="text-[14px] font-semibold" style={{ color: 'var(--fg-1)' }}>脱敏备份 JSON 预览</span>
            <button
              type="button" onClick={handleCopy}
              className="lg-press inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-[13px] font-medium transition-colors"
              style={{ backgroundColor: copied ? 'var(--ok-soft)' : 'var(--subtle)', color: copied ? 'var(--ok)' : 'var(--fg-1)', border: '1px solid var(--hairline)' }}
            >
              {copied ? <Check size={14} /> : <Copy size={14} />}
              <span>{copied ? '已复制' : '一键复制 JSON'}</span>
            </button>
          </div>
          <pre
            className="iris-scroll max-h-44 overflow-auto rounded-[12px] p-3 text-[13px] leading-relaxed"
            style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)', border: '1px solid var(--hairline)' }}
          >
            {sanitizedJson}
          </pre>
        </div>

        <div className="flex flex-col gap-2.5 pt-4" style={{ borderTop: '1px solid var(--hairline)' }}>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="text-[14px] font-semibold" style={{ color: 'var(--fg-1)' }}>从 JSON 恢复配置</span>
            <button
              type="button" onClick={() => { setRestoreInput(sanitizedJson); setRestoreStatus(null); }}
              className="lg-press rounded-full px-3 py-1 text-[13px] transition-colors"
              style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
            >
              填入当前导出示例
            </button>
          </div>

          <textarea
            rows={4} value={restoreInput}
            onChange={(e) => { setRestoreInput(e.target.value); setRestoreStatus(null); }}
            placeholder="在此粘贴导出的脱敏备份 JSON 内容..."
            className="iris-scroll w-full rounded-[12px] p-3 text-[13px] outline-none transition-colors"
            style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-1)', border: '1px solid var(--hairline)' }}
          />

          {restoreStatus && (
            <p className="text-[13px] font-medium" style={{ color: restoreStatus.ok ? 'var(--ok)' : 'var(--err)' }}>{restoreStatus.msg}</p>
          )}

          <div className="flex items-center justify-end gap-2">
            <button
              type="button" onClick={() => store.setBackupModalOpen(false)}
              className="lg-press rounded-full px-4 py-2 text-[13px] font-medium transition-colors"
              style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
            >
              取消
            </button>
            <button
              type="button" onClick={handleRestore} disabled={!restoreInput.trim()}
              className="lg-press inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors disabled:opacity-45"
              style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
            >
              <Upload size={14} /><span>确认覆盖恢复</span>
            </button>
          </div>
        </div>
      </div>
    </GlassModalShell>
  );
}

export function AppUpdateModal({ store }: { store: IrisStore }) {
  const { updateState } = store;
  const isMandatory = updateState.mandatory;
  const handleClose = () => { if (!isMandatory) store.setUpdateModalOpen(false); };

  return (
    <GlassModalShell
      open={store.updateModalOpen}
      onClose={handleClose}
      hideClose={isMandatory}
      title={isMandatory ? '发现安全与协议强制升级' : 'Irisoptic 版本更新'}
      icon={<ArrowUpCircle size={18} style={{ color: isMandatory ? 'var(--err)' : 'var(--accent)' }} />}
    >
      <div className="flex flex-col gap-4 px-5 py-4">
        {isMandatory && (
          <div className="flex items-start gap-2.5 rounded-[12px] px-3.5 py-2.5" style={{ backgroundColor: 'var(--err-soft)', color: 'var(--err)' }}>
            <ShieldAlert size={17} className="mt-0.5 shrink-0" />
            <span className="text-[13px] font-medium leading-relaxed">
              当前版本协议签名已过期，需升级至 v{updateState.latestVersion} 后方可继续访问在线片源。
            </span>
          </div>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="tabular-nums text-[14px]" style={{ color: 'var(--fg-2)' }}>当前版本 v{updateState.currentVersion}</span>
          <span className="tabular-nums rounded-full px-3 py-0.5 text-[13px] font-semibold" style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}>
            目标版本 v{updateState.latestVersion}
          </span>
        </div>

        <div className="flex flex-col gap-2 py-3" style={{ borderTop: '1px solid var(--hairline)', borderBottom: '1px solid var(--hairline)' }}>
          <span className="text-[14px] font-semibold" style={{ color: 'var(--fg-1)' }}>本次更新日志</span>
          <ul className="flex flex-col gap-1.5">
            {updateState.notes.map((note, idx) => (
              <li key={idx} className="flex items-start gap-2 text-[13px] leading-relaxed" style={{ color: 'var(--fg-2)' }}>
                <CheckCircle2 size={14} className="mt-0.5 shrink-0" style={{ color: 'var(--ok)' }} /><span>{note}</span>
              </li>
            ))}
          </ul>
        </div>

        {(updateState.status === 'downloading' || updateState.status === 'ready') && (
          <div className="flex flex-col gap-2">
            <div className="flex items-center justify-between text-[13px]">
              <span style={{ color: 'var(--fg-2)' }}>{updateState.status === 'ready' ? '安装包校验完成' : '正在拉取增量差分包...'}</span>
              <span className="tabular-nums font-semibold" style={{ color: 'var(--fg-1)' }}>{updateState.progressPct}%</span>
            </div>
            <div className="h-2 w-full overflow-hidden rounded-full" style={{ backgroundColor: 'var(--subtle)' }}>
              <div
                className="h-full rounded-full transition-[width] duration-300"
                style={{ width: `${updateState.progressPct}%`, backgroundColor: updateState.status === 'ready' ? 'var(--ok)' : 'var(--accent)' }}
              />
            </div>
          </div>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
          {isMandatory ? (
            <button
              type="button" onClick={store.triggerMandatoryUpdatePreview}
              className="lg-press rounded-full px-3.5 py-2 text-[13px] font-medium transition-colors"
              style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)', border: '1px solid var(--hairline)' }}
            >
              退出强制预览
            </button>
          ) : (
            <button
              type="button" onClick={handleClose}
              className="lg-press rounded-full px-4 py-2 text-[13px] font-medium transition-colors"
              style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
            >
              稍后提醒
            </button>
          )}

          <div className="flex items-center gap-2">
            {(updateState.status === 'idle' || updateState.status === 'checking') && (
              <button
                type="button" onClick={store.checkAppUpdate} disabled={updateState.status === 'checking'}
                className="lg-press inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors"
                style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
              >
                <RefreshCw size={14} className={updateState.status === 'checking' ? 'animate-spin' : undefined} />
                <span>{updateState.status === 'checking' ? '检查中...' : '检查更新'}</span>
              </button>
            )}
            {updateState.status === 'available' && (
              <button
                type="button" onClick={store.downloadAppUpdate}
                className="lg-press inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors"
                style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
              >
                <Download size={14} /><span>立即下载更新</span>
              </button>
            )}
            {updateState.status === 'downloading' && (
              <button
                type="button" disabled
                className="inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-semibold opacity-65"
                style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
              >
                <RefreshCw size={14} className="animate-spin" />
                <span className="tabular-nums">下载中 {updateState.progressPct}%</span>
              </button>
            )}
            {updateState.status === 'ready' && (
              <button
                type="button"
                onClick={() => {
                  if (isMandatory) store.triggerMandatoryUpdatePreview();
                  store.setUpdateModalOpen(false);
                  store.notify(`已模拟安装并升级至 v${updateState.latestVersion}`);
                }}
                className="lg-press inline-flex items-center gap-1.5 rounded-full px-4 py-2 text-[13px] font-semibold transition-colors"
                style={{ backgroundColor: 'var(--ok)', color: '#ffffff' }}
              >
                <CheckCircle2 size={14} /><span>重启并完成升级</span>
              </button>
            )}
          </div>
        </div>
      </div>
    </GlassModalShell>
  );
}
