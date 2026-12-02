import { useMemo, useState } from 'react';
import {
  Activity, AlertTriangle, Check, CheckCircle2, Clock, Globe, Layers,
  Link2, QrCode, RefreshCw, Search, Server, Smartphone, Star, X,
} from 'lucide-react';
import { AnimatePresence, motion } from 'motion/react';
import type { IrisStore } from '../../state/useIrisStore';

export { AppUpdateModal, BackupRestoreModal, CommandPaletteModal } from './CoreSystemModals';

const REPO_PRESETS = [
  { label: '预设：4K 影迷精选仓', url: 'https://mirror.irisoptic.org/repo/cinema-4k.json' },
  { label: '预设：本地家庭归档配置', url: 'https://local.irisoptic.org/config/home-vault.json' },
  { label: '预设：无效地址校验', url: 'invalid-local-path' },
];

function buildQrMatrix(token: string): boolean[][] {
  const size = 21;
  let hash = 2166136261;
  for (let i = 0; i < token.length; i += 1) {
    hash ^= token.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  const inFinder = (r: number, c: number) =>
    (r < 7 && c < 7) || (r < 7 && c >= size - 7) || (r >= size - 7 && c < 7);

  const finderCell = (r: number, c: number) => {
    const lr = r >= size - 7 ? r - (size - 7) : r;
    const lc = c >= size - 7 ? c - (size - 7) : c;
    if (lr === 0 || lr === 6 || lc === 0 || lc === 6) return true;
    if (lr >= 2 && lr <= 4 && lc >= 2 && lc <= 4) return true;
    return false;
  };

  const matrix: boolean[][] = [];
  for (let r = 0; r < size; r += 1) {
    const row: boolean[] = [];
    for (let c = 0; c < size; c += 1) {
      if (inFinder(r, c)) {
        row.push(finderCell(r, c));
      } else if (r === 6 || c === 6) {
        row.push((r + c) % 2 === 0);
      } else {
        const bit = ((hash ^ (r * 31 + c * 17)) >>> ((r + c) % 16)) & 1;
        row.push(bit === 1 || (r * c + token.length) % 5 === 0);
      }
    }
    matrix.push(row);
  }
  return matrix;
}

export function RepoSiteModal({ store }: { store: IrisStore }) {
  const [urlInput, setUrlInput] = useState('https://mirror.irisoptic.org/repo/uhd-community.json');
  const [benchmarking, setBenchmarking] = useState(false);

  const handleBenchmark = () => {
    setBenchmarking(true);
    store.runSiteBenchmark();
    window.setTimeout(() => setBenchmarking(false), 620);
  };

  const preview = store.repoPreview;

  return (
    <AnimatePresence>
      {store.repoModalOpen && (
        <motion.div
          initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}
          transition={{ duration: 0.16 }}
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          style={{ backgroundColor: 'rgba(0, 0, 0, 0.58)' }}
          onClick={() => store.setRepoModalOpen(false)}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} exit={{ opacity: 0, scale: 0.97 }}
            transition={{ duration: 0.18 }}
            className="lg-popover flex max-h-[88vh] w-full max-w-4xl flex-col overflow-hidden rounded-[18px]"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-4" style={{ borderBottom: '1px solid var(--hairline)' }}>
              <div className="flex items-center gap-2.5">
                <Layers size={18} style={{ color: 'var(--accent)' }} />
                <h3 className="text-[17px] font-semibold" style={{ color: 'var(--fg-1)' }}>
                  多仓订阅预览与站源测速管理
                </h3>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button" onClick={handleBenchmark} disabled={benchmarking}
                  className="lg-press inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-[13px] font-medium transition-colors"
                  style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}
                >
                  <Activity size={14} className={benchmarking ? 'animate-pulse' : undefined} />
                  <span>{benchmarking ? '并发测速中...' : '一键全站延迟测速'}</span>
                </button>
                <button
                  type="button" onClick={() => store.setRepoModalOpen(false)} aria-label="关闭多仓管理"
                  className="lg-press-sm rounded-full p-1.5 transition-colors"
                  style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
                >
                  <X size={16} />
                </button>
              </div>
            </div>

            {benchmarking && <div className="iris-pipeline-bar" />}

            <div className="iris-scroll flex flex-col gap-6 overflow-y-auto px-5 py-4">
              <section className="flex flex-col gap-3 pb-5" style={{ borderBottom: '1px solid var(--hairline)' }}>
                <div className="flex items-center gap-2">
                  <Link2 size={15} style={{ color: 'var(--accent)' }} />
                  <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>
                    远程订阅与本地预设导入
                  </span>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <input
                    type="text" value={urlInput}
                    onChange={(e) => setUrlInput(e.target.value)}
                    placeholder="输入 http:// 或 https:// 多仓配置订阅地址"
                    className="min-w-[240px] flex-1 rounded-[10px] px-3.5 py-2 text-[14px] outline-none transition-colors"
                    style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-1)', border: '1px solid var(--hairline)' }}
                  />
                  <button
                    type="button" onClick={() => store.importRepoPreview(urlInput)}
                    className="lg-press rounded-full px-4 py-2 text-[13px] font-semibold transition-colors"
                    style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
                  >
                    解析预览
                  </button>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  {REPO_PRESETS.map((preset) => (
                    <button
                      key={preset.label} type="button"
                      onClick={() => { setUrlInput(preset.url); store.importRepoPreview(preset.url); }}
                      className="lg-press rounded-full px-3 py-1 text-[13px] transition-colors"
                      style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)', border: '1px solid var(--hairline)' }}
                    >
                      {preset.label}
                    </button>
                  ))}
                </div>

                {preview && (
                  <div
                    className="mt-1 flex flex-wrap items-center justify-between gap-3 rounded-[14px] px-4 py-3"
                    style={{
                      backgroundColor: preview.valid ? 'var(--ok-soft)' : 'var(--err-soft)',
                      border: '1px solid var(--hairline)',
                    }}
                  >
                    <div className="flex flex-col gap-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>
                          {preview.name}
                        </span>
                        <span className="text-[13px]" style={{ color: preview.valid ? 'var(--ok)' : 'var(--err)' }}>
                          {preview.valid ? '校验通过' : preview.error}
                        </span>
                      </div>
                      <div className="tabular-nums flex flex-wrap items-center gap-3 text-[13px]" style={{ color: 'var(--fg-2)' }}>
                        <span>{preview.protocolSummary}</span>
                        {preview.valid && (
                          <span>{preview.siteCount} 站源 · {preview.liveCount} 直播 · {preview.latencyMs} ms</span>
                        )}
                      </div>
                    </div>

                    {preview.valid && (
                      <button
                        type="button" onClick={() => store.applyImportedRepo()}
                        className="lg-press inline-flex items-center gap-1.5 rounded-full px-4 py-1.5 text-[13px] font-semibold transition-colors"
                        style={{ backgroundColor: 'var(--ok)', color: '#ffffff' }}
                      >
                        <Check size={14} />
                        <span>确认导入并启用</span>
                      </button>
                    )}
                  </div>
                )}
              </section>

              <section className="flex flex-col gap-2 pb-5" style={{ borderBottom: '1px solid var(--hairline)' }}>
                <div className="flex items-center justify-between">
                  <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>已配置仓库列表</span>
                  <span className="tabular-nums text-[13px]" style={{ color: 'var(--fg-3)' }}>共 {store.repos.length} 个仓库</span>
                </div>
                <div className="flex flex-col">
                  {store.repos.map((repo, idx) => {
                    const active = repo.id === store.activeRepoId;
                    return (
                      <div
                        key={repo.id}
                        className="flex flex-wrap items-center justify-between gap-3 py-3"
                        style={{ borderBottom: idx === store.repos.length - 1 ? 'none' : '1px solid var(--hairline)' }}
                      >
                        <div className="flex flex-col gap-0.5">
                          <div className="flex flex-wrap items-center gap-2">
                            <span className="text-[14px] font-semibold" style={{ color: 'var(--fg-1)' }}>{repo.name}</span>
                            {active && (
                              <span className="rounded-full px-2.5 py-0.5 text-[13px] font-medium" style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}>
                                当前启用
                              </span>
                            )}
                          </div>
                          <span className="tabular-nums text-[13px]" style={{ color: 'var(--fg-2)' }}>
                            {repo.line} · {repo.siteCount} 站源 · {repo.liveCount} 直播 · {repo.latencyMs} ms · {repo.updatedAt}
                          </span>
                        </div>
                        <button
                          type="button" onClick={() => store.selectRepo(repo.id)} disabled={active}
                          className="lg-press rounded-full px-3.5 py-1.5 text-[13px] font-medium transition-colors disabled:opacity-50"
                          style={{
                            backgroundColor: active ? 'var(--subtle)' : 'var(--sel-pill)',
                            color: active ? 'var(--fg-3)' : 'var(--fg-1)',
                          }}
                        >
                          {active ? '使用中' : '切换此仓'}
                        </button>
                      </div>
                    );
                  })}
                </div>
              </section>

              <section className="flex flex-col gap-2">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <Server size={15} style={{ color: 'var(--accent)' }} />
                    <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>当前仓站源管理</span>
                  </div>
                  <span className="tabular-nums text-[13px]" style={{ color: 'var(--fg-3)' }}>
                    {store.sites.filter((s) => s.enabled).length} / {store.sites.length} 启用
                  </span>
                </div>

                <div className="flex flex-col">
                  {store.sites.map((site, idx) => {
                    const statusColor = site.status === 'ok' ? 'var(--ok)' : site.status === 'slow' ? 'var(--warn)' : 'var(--err)';
                    const barPct = site.status === 'error' ? 100 : Math.max(12, Math.min(100, Math.round((site.latencyMs / 300) * 100)));
                    return (
                      <div
                        key={site.id}
                        className="flex flex-wrap items-center justify-between gap-3 py-3"
                        style={{ borderBottom: idx === store.sites.length - 1 ? 'none' : '1px solid var(--hairline)' }}
                      >
                        <div className="flex min-w-[220px] flex-1 flex-col gap-1">
                          <div className="flex flex-wrap items-center gap-2">
                            <span className="text-[14px] font-semibold" style={{ color: 'var(--fg-1)' }}>{site.name}</span>
                            <span className="rounded-full px-2.5 py-0.5 text-[13px]" style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}>
                              {site.protocol}
                            </span>
                            {site.active && (
                              <span className="inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[13px] font-medium" style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}>
                                <Star size={12} />
                                <span>主站</span>
                              </span>
                            )}
                          </div>
                          <div className="flex items-center gap-3">
                            <div className="h-1.5 w-28 overflow-hidden rounded-full" style={{ backgroundColor: 'var(--subtle)' }}>
                              <div className="h-full rounded-full transition-[width] duration-300" style={{ width: `${barPct}%`, backgroundColor: statusColor }} />
                            </div>
                            <span className="tabular-nums text-[13px] font-medium" style={{ color: statusColor }}>
                              {site.status === 'error' ? '握手超时' : `${site.latencyMs} ms`}
                            </span>
                          </div>
                        </div>

                        <div className="flex flex-wrap items-center gap-2">
                          <button
                            type="button" onClick={() => store.selectActiveSite(site.id)} disabled={site.active}
                            className="lg-press rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors disabled:opacity-45"
                            style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-1)', border: '1px solid var(--hairline)' }}
                          >
                            {site.active ? '当前主站' : '设为主站'}
                          </button>
                          <button
                            type="button" onClick={() => store.toggleSiteEnabled(site.id)}
                            className="lg-press inline-flex items-center gap-1 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors"
                            style={{
                              backgroundColor: site.enabled ? 'var(--ok-soft)' : 'var(--subtle)',
                              color: site.enabled ? 'var(--ok)' : 'var(--fg-3)',
                            }}
                          >
                            <Globe size={13} />
                            <span>{site.enabled ? '已启用' : '已禁用'}</span>
                          </button>
                          <button
                            type="button" onClick={() => store.toggleSiteSearchable(site.id)}
                            className="lg-press inline-flex items-center gap-1 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors"
                            style={{
                              backgroundColor: site.searchable ? 'var(--info-soft)' : 'var(--subtle)',
                              color: site.searchable ? 'var(--info)' : 'var(--fg-3)',
                            }}
                          >
                            <Search size={13} />
                            <span>{site.searchable ? '参与检索' : '跳过检索'}</span>
                          </button>
                        </div>
                      </div>
                    );
                  })}
                </div>
              </section>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}

export function PanQrLoginModal({ store }: { store: IrisStore }) {
  const session = store.qrSession;
  const matrix = useMemo(() => buildQrMatrix(session?.codeToken ?? 'IRIS-DEFAULT'), [session?.codeToken]);

  const stageLabel = !session ? ''
    : session.stage === 'waiting' ? `请使用手机端 ${session.providerName} App 扫描二维码`
      : session.stage === 'scanned' ? '已成功扫码，请在手机端点击确认授权'
        : session.stage === 'success' ? '授权成功，即将自动续接原影片播放'
          : '二维码已过期，请刷新二维码后重试';

  return (
    <AnimatePresence>
      {session && (
        <motion.div
          initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }}
          transition={{ duration: 0.16 }}
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          style={{ backgroundColor: 'rgba(0, 0, 0, 0.62)' }}
          onClick={store.closePanQrLogin}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.96 }} animate={{ opacity: 1, scale: 1 }} exit={{ opacity: 0, scale: 0.96 }}
            transition={{ duration: 0.18 }}
            className="lg-popover flex w-full max-w-md flex-col overflow-hidden rounded-[18px]"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between px-5 py-4" style={{ borderBottom: '1px solid var(--hairline)' }}>
              <div className="flex items-center gap-2.5">
                <QrCode size={18} style={{ color: 'var(--accent)' }} />
                <h3 className="text-[17px] font-semibold" style={{ color: 'var(--fg-1)' }}>
                  {session.providerName} 扫码授权
                </h3>
              </div>
              <button
                type="button" onClick={store.closePanQrLogin} aria-label="关闭扫码登录"
                className="lg-press-sm rounded-full p-1.5 transition-colors"
                style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
              >
                <X size={16} />
              </button>
            </div>

            <div className="flex flex-col items-center gap-4 px-5 py-5">
              {session.resumeAction && (
                <div className="w-full rounded-[12px] px-3.5 py-2 text-center text-[13px] font-medium" style={{ backgroundColor: 'var(--info-soft)', color: 'var(--info)' }}>
                  授权完成后将自动续接当前影片继续播放
                </div>
              )}

              <div className="relative flex h-52 w-52 items-center justify-center rounded-[16px] bg-white p-3.5 shadow-inner">
                <svg viewBox="0 0 21 21" className="h-full w-full" shapeRendering="crispEdges">
                  {matrix.map((row, r) =>
                    row.map((dark, c) =>
                      dark ? <rect key={`${r}-${c}`} x={c} y={r} width={1} height={1} fill="#111113" /> : null,
                    ),
                  )}
                </svg>

                {session.stage !== 'waiting' && (
                  <div
                    className="absolute inset-0 flex flex-col items-center justify-center gap-2 rounded-[16px] px-4 text-center backdrop-blur-md"
                    style={{ backgroundColor: 'rgba(18, 18, 22, 0.84)', color: '#f5f5f7' }}
                  >
                    {session.stage === 'scanned' && <Smartphone size={30} style={{ color: 'var(--warn)' }} />}
                    {session.stage === 'success' && <CheckCircle2 size={32} style={{ color: 'var(--ok)' }} />}
                    {session.stage === 'expired' && <AlertTriangle size={30} style={{ color: 'var(--err)' }} />}
                    <span className="text-[14px] font-semibold">
                      {session.stage === 'scanned' ? '已扫码待确认' : session.stage === 'success' ? '授权成功' : '二维码已过期'}
                    </span>
                    {session.stage === 'expired' && (
                      <button
                        type="button" onClick={() => store.advancePanQrStage('waiting')}
                        className="lg-press mt-1 inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-[13px] font-semibold"
                        style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
                      >
                        <RefreshCw size={13} />
                        <span>刷新二维码</span>
                      </button>
                    )}
                  </div>
                )}
              </div>

              <div className="flex flex-col items-center gap-1 text-center">
                <span className="text-[14px] font-medium" style={{ color: 'var(--fg-1)' }}>{stageLabel}</span>
                <span className="tabular-nums inline-flex items-center gap-1.5 text-[13px]" style={{ color: 'var(--fg-3)' }}>
                  <Clock size={13} />
                  <span>会话令牌：{session.codeToken}</span>
                </span>
              </div>

              <div className="w-full pt-3" style={{ borderTop: '1px solid var(--hairline)' }}>
                <div className="mb-2 flex items-center justify-between text-[13px]" style={{ color: 'var(--fg-3)' }}>
                  <span>原型状态步进控制</span>
                  <span>阶段：{session.stage}</span>
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <button
                    type="button" onClick={() => store.advancePanQrStage('scanned')}
                    className="lg-press rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors"
                    style={{ backgroundColor: 'var(--warn-soft)', color: 'var(--warn)' }}
                  >
                    模拟已扫码
                  </button>
                  <button
                    type="button" onClick={() => store.advancePanQrStage('success')}
                    className="lg-press rounded-full px-3 py-1.5 text-[13px] font-semibold transition-colors"
                    style={{ backgroundColor: 'var(--ok-soft)', color: 'var(--ok)' }}
                  >
                    模拟确认授权
                  </button>
                  <button
                    type="button" onClick={() => store.advancePanQrStage('expired')}
                    className="lg-press rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors"
                    style={{ backgroundColor: 'var(--err-soft)', color: 'var(--err)' }}
                  >
                    模拟过期
                  </button>
                  <button
                    type="button" onClick={() => store.advancePanQrStage('waiting')}
                    className="lg-press rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors"
                    style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-1)', border: '1px solid var(--hairline)' }}
                  >
                    刷新二维码
                  </button>
                </div>
              </div>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
