import { useState } from 'react';
import {
  Check,
  ChevronDown,
  ChevronUp,
  Cloud,
  Download,
  Eye,
  EyeOff,
  HardDrive,
  KeyRound,
  Package,
  Plus,
  QrCode,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  Trash2,
  Upload,
} from 'lucide-react';
import { TMDB_REGION_PRESETS } from '../../data/catalog';
import type { SharedIrisState } from '../../lib/appContext';
import type { PanProviderId } from '../../lib/tvboxLogic';
import { AppleSwitch } from './AppleSwitch';

interface SectionProps {
  state: SharedIrisState;
  compact?: boolean;
  darkSurface?: boolean;
}

function cardClass(darkSurface?: boolean) {
  return darkSurface
    ? 'surface-cinema-glass rounded-[18px] p-5 text-white'
    : 'surface-glass rounded-[18px] p-5 text-[var(--ink-1)]';
}

function inputClass(darkSurface?: boolean) {
  return darkSurface
    ? 'h-9.5 w-full rounded-[10px] border border-white/18 bg-black/35 px-3 text-[12.5px] text-white placeholder:text-white/40 focus:border-[#7ae2ec] focus:outline-none'
    : 'h-9.5 w-full rounded-[10px] border border-[var(--hairline-strong)] bg-[var(--surface-elevated)] px-3 text-[12.5px] text-[var(--ink-1)] placeholder:text-[var(--ink-3)] focus:border-[var(--accent)] focus:outline-none';
}

export function TmdbConfigSection({ state, compact = false, darkSurface = false }: SectionProps) {
  const { tmdbConfig, onUpdateTmdbConfig, onTestTmdbConnection } = state;
  const [apiKey, setApiKey] = useState(tmdbConfig.apiKey);
  const [region, setRegion] = useState(tmdbConfig.region);
  const [apiProxy, setApiProxy] = useState(tmdbConfig.apiProxy);
  const [imageProxy, setImageProxy] = useState(tmdbConfig.imageProxy);
  const [showKey, setShowKey] = useState(false);

  const muted = darkSurface ? 'text-white/60' : 'text-[var(--ink-3)]';

  return (
    <div className={cardClass(darkSurface)}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div className="flex items-center gap-2 text-[14.5px] font-bold">
            <Sparkles className="h-4 w-4 text-[var(--accent)]" />
            <span>TMDB 影库数据源</span>
            <span
              className={`font-tech rounded-full px-2 py-0.5 text-[10.5px] font-semibold ${
                tmdbConfig.status === 'ok'
                  ? 'bg-[var(--ok)]/16 text-[var(--ok)]'
                  : tmdbConfig.status === 'missing'
                    ? 'bg-[var(--warn)]/16 text-[var(--warn)]'
                    : 'bg-[var(--accent-soft)] text-[var(--accent)]'
              }`}
            >
              {tmdbConfig.status === 'ok'
                ? `已连通 · ${tmdbConfig.latencyMs}ms`
                : tmdbConfig.status === 'testing'
                  ? '测试中…'
                  : '未配置 Key'}
            </span>
          </div>
          <p className={`mt-0.5 text-[12px] ${muted}`}>
            驱动首页放映室、片库 Discover 筛选与完整影片档案元数据
          </p>
        </div>
      </div>

      <div className={`mt-4 grid gap-3 ${compact ? 'grid-cols-1' : 'grid-cols-2'}`}>
        <div className={compact ? '' : 'col-span-2'}>
          <label className={`mb-1 block text-[11.5px] font-medium ${muted}`}>
            TMDB API Key / Read Access Token
          </label>
          <div className="relative flex items-center gap-2">
            <input
              type={showKey ? 'text' : 'password'}
              value={apiKey}
              onChange={(e) => setApiKey(e.target.value)}
              placeholder="输入 TMDB v3 API Key 或 v4 Bearer Token（留空可体验未配置引导状态）"
              className={`${inputClass(darkSurface)} pr-10 font-tech`}
            />
            <button
              type="button"
              onClick={() => setShowKey((v) => !v)}
              aria-label={showKey ? '隐藏密钥' : '显示密钥'}
              className={`absolute right-2.5 ${muted} hover:text-[var(--accent)]`}
            >
              {showKey ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
            </button>
          </div>
        </div>

        <div className={compact ? '' : 'col-span-2'}>
          <label className={`mb-1 block text-[11.5px] font-medium ${muted}`}>
            发行地区偏好（Region）
          </label>
          <div className="flex flex-wrap items-center gap-1.5">
            {TMDB_REGION_PRESETS.map((preset) => {
              const active = region === preset.code;
              return (
                <button
                  key={preset.code}
                  type="button"
                  onClick={() => setRegion(preset.code)}
                  className={`font-tech h-7.5 rounded-full px-2.5 text-[11.5px] font-semibold transition-colors ${
                    active
                      ? darkSurface
                        ? 'bg-white text-[#090a0e]'
                        : 'btn-primary-ui'
                      : darkSurface
                        ? 'bg-white/10 text-white/75 hover:bg-white/16'
                        : 'btn-ui-subtle text-[var(--ink-2)]'
                  }`}
                >
                  {preset.code} · {preset.label}
                </button>
              );
            })}
          </div>
        </div>

        <div>
          <label className={`mb-1 block text-[11.5px] font-medium ${muted}`}>API 反代地址</label>
          <input
            type="text"
            value={apiProxy}
            onChange={(e) => setApiProxy(e.target.value)}
            placeholder="https://api.themoviedb.org/3"
            className={`${inputClass(darkSurface)} font-tech`}
          />
        </div>

        <div>
          <label className={`mb-1 block text-[11.5px] font-medium ${muted}`}>图片反代地址</label>
          <input
            type="text"
            value={imageProxy}
            onChange={(e) => setImageProxy(e.target.value)}
            placeholder="https://image.tmdb.org/t/p"
            className={`${inputClass(darkSurface)} font-tech`}
          />
        </div>
      </div>

      <div className="mt-4 flex flex-wrap items-center gap-2.5">
        <button
          type="button"
          onClick={() =>
            onUpdateTmdbConfig({
              apiKey: apiKey.trim(),
              region,
              apiProxy: apiProxy.trim(),
              imageProxy: imageProxy.trim(),
              status: apiKey.trim() ? 'ok' : 'missing',
            })
          }
          className={
            darkSurface
              ? 'btn-primary-cinema h-9 rounded-full px-4 text-[12.5px] font-semibold'
              : 'btn-primary-ui h-9 rounded-full px-4 text-[12.5px] font-semibold'
          }
        >
          保存 TMDB 配置
        </button>
        <button
          type="button"
          onClick={onTestTmdbConnection}
          className={`flex h-9 items-center gap-1.5 rounded-full px-4 text-[12.5px] font-semibold ${
            darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
          }`}
        >
          <RefreshCw className={`h-3.5 w-3.5 ${tmdbConfig.status === 'testing' ? 'animate-spin' : ''}`} />
          <span>测试连通性</span>
        </button>
      </div>
    </div>
  );
}

export function SourcePackSection({ state, darkSurface = false }: SectionProps) {
  const { sourcePack, onCheckSourcePackUpdate, onInstallSourcePack, onUninstallSourcePack } = state;
  const [manifestInput, setManifestInput] = useState(sourcePack.manifestUrl);
  const muted = darkSurface ? 'text-white/60' : 'text-[var(--ink-3)]';

  return (
    <div className={cardClass(darkSurface)}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex flex-wrap items-center gap-2 text-[14.5px] font-bold">
            <Package className="h-4 w-4 text-[var(--accent)]" />
            <span>纯 JS 源包热更新 (Irisoptic-Sources v2)</span>
            <span
              className={`font-tech rounded-full px-2 py-0.5 text-[10.5px] font-semibold ${
                sourcePack.installed
                  ? 'bg-[var(--ok)]/16 text-[var(--ok)]'
                  : 'bg-[var(--warn)]/16 text-[var(--warn)]'
              }`}
            >
              {sourcePack.installed ? `v${sourcePack.version} · ${sourcePack.siteCount} 站` : '未安装'}
            </span>
          </div>
          <p className={`mt-0.5 text-[12px] ${muted}`}>
            免重启沙箱热更新纯 JS 爬虫规则，支持跨 Windows / Android TV / 手机同步运行
          </p>
        </div>
        {sourcePack.installed && (
          <span className={`font-tech text-[11px] ${muted}`}>更新于 {sourcePack.updatedAt}</span>
        )}
      </div>

      {sourcePack.updateAvailable && (
        <div className="mt-3 flex items-center justify-between rounded-[12px] border border-[var(--accent)]/40 bg-[var(--accent-soft)] px-3.5 py-2 text-[12px]">
          <span>发现新版本源包 v{sourcePack.updateAvailable}（新增 2 个 4K 网盘直连站）</span>
          <button
            type="button"
            onClick={() => onInstallSourcePack(manifestInput)}
            className="font-semibold text-[var(--accent)] hover:underline"
          >
            立即热更新
          </button>
        </div>
      )}

      <div className="mt-3.5 flex flex-wrap items-center gap-2">
        <input
          type="text"
          value={manifestInput}
          onChange={(e) => setManifestInput(e.target.value)}
          placeholder="输入 manifest.json 源包订阅地址"
          className={`${inputClass(darkSurface)} min-w-[220px] flex-1 font-tech`}
        />
        <button
          type="button"
          onClick={() => onInstallSourcePack(manifestInput)}
          className={
            darkSurface
              ? 'btn-primary-cinema h-9.5 shrink-0 rounded-full px-4 text-[12.5px] font-semibold'
              : 'btn-primary-ui h-9.5 shrink-0 rounded-full px-4 text-[12.5px] font-semibold'
          }
        >
          {sourcePack.installed ? '安装 / 更新源包' : '安装源包'}
        </button>
        <button
          type="button"
          onClick={onCheckSourcePackUpdate}
          className={`flex h-9.5 shrink-0 items-center gap-1.5 rounded-full px-3.5 text-[12.5px] font-semibold ${
            darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
          }`}
        >
          <RefreshCw className={`h-3.5 w-3.5 ${sourcePack.checking ? 'animate-spin' : ''}`} />
          <span>检查更新</span>
        </button>
        {sourcePack.installed && (
          <button
            type="button"
            onClick={onUninstallSourcePack}
            className="flex h-9.5 shrink-0 items-center gap-1 rounded-full border border-[var(--danger)]/35 px-3.5 text-[12px] font-semibold text-[var(--danger)] hover:bg-[var(--danger)]/10"
          >
            <Trash2 className="h-3.5 w-3.5" />
            <span>卸载源包</span>
          </button>
        )}
      </div>
    </div>
  );
}

export function PanAccountsSection({ state, darkSurface = false }: SectionProps) {
  const { panAccounts, onSavePanAccount, onVerifyPanAccount, onRemovePanAccount, onOpenPanQrLogin } =
    state;
  const [openId, setOpenId] = useState<PanProviderId | null>('aliyun');
  const [drafts, setDrafts] = useState<Record<string, Record<string, string>>>({});
  const muted = darkSurface ? 'text-white/60' : 'text-[var(--ink-3)]';

  const configuredCount = panAccounts.filter((p) => p.configured).length;

  return (
    <div className={cardClass(darkSurface)}>
      <div className="mb-3 flex items-center justify-between gap-2">
        <div>
          <div className="flex items-center gap-2 text-[14.5px] font-bold">
            <Cloud className="h-4 w-4 text-[var(--accent)]" />
            <span>网盘账号凭证管理（9 大网盘）</span>
          </div>
          <p className={`mt-0.5 text-[12px] ${muted}`}>
            已配置 {configuredCount} / {panAccounts.length} 个网盘 · 支持扫码免输 Cookie 与一键校验
          </p>
        </div>
      </div>

      <div className={`divide-y ${darkSurface ? 'divide-white/10' : 'divide-[var(--hairline)]'}`}>
        {panAccounts.map((pan) => {
          const expanded = openId === pan.id;
          const curDraft = drafts[pan.id] ?? pan.values;
          const badge =
            pan.status === 'ok'
              ? { label: '已授权', cls: 'bg-[var(--ok)]/16 text-[var(--ok)]' }
              : pan.status === 'expired'
                ? { label: '令牌已过期', cls: 'bg-[var(--danger)]/16 text-[var(--danger)]' }
                : pan.status === 'quota_full'
                  ? { label: '空间已满', cls: 'bg-[var(--warn)]/16 text-[var(--warn)]' }
                  : pan.status === 'verifying'
                    ? { label: '验证中…', cls: 'bg-[var(--accent-soft)] text-[var(--accent)]' }
                    : { label: '未配置', cls: darkSurface ? 'bg-white/10 text-white/55' : 'bg-[var(--soft-fill)] text-[var(--ink-3)]' };

          return (
            <div key={pan.id} className="py-3 first:pt-1 last:pb-1">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <button
                  type="button"
                  onClick={() => setOpenId(expanded ? null : pan.id)}
                  className="flex min-w-0 flex-1 items-center gap-2.5 text-left"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-[13.5px] font-bold">{pan.name}</span>
                      <span className={`font-tech rounded-full px-2 py-0.5 text-[10.5px] font-semibold ${badge.cls}`}>
                        {badge.label}
                      </span>
                      {pan.accountLabel && (
                        <span className={`font-tech truncate text-[11.5px] ${muted}`}>
                          {pan.accountLabel}
                        </span>
                      )}
                    </div>
                    <div className={`mt-0.5 truncate text-[11.5px] ${muted}`}>
                      {pan.quotaText ?? pan.subtitle}
                    </div>
                  </div>
                </button>

                <div className="flex shrink-0 items-center gap-1.5">
                  {pan.supportsQr && (
                    <button
                      type="button"
                      onClick={() => onOpenPanQrLogin(pan.id)}
                      className={`flex h-8 items-center gap-1 rounded-full px-3 text-[11.5px] font-semibold ${
                        pan.status === 'expired'
                          ? darkSurface
                            ? 'btn-primary-cinema'
                            : 'btn-primary-ui'
                          : darkSurface
                            ? 'btn-cinema-frosted'
                            : 'btn-ui-subtle'
                      }`}
                    >
                      <QrCode className="h-3.5 w-3.5" />
                      <span>扫码登录</span>
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => setOpenId(expanded ? null : pan.id)}
                    className={`flex h-8 items-center gap-1 rounded-full px-3 text-[11.5px] font-semibold ${
                      darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
                    }`}
                  >
                    <span>配置</span>
                    {expanded ? <ChevronUp className="h-3.5 w-3.5" /> : <ChevronDown className="h-3.5 w-3.5" />}
                  </button>
                </div>
              </div>

              {expanded && (
                <div
                  className={`mt-3 space-y-2.5 rounded-[14px] p-3.5 ${
                    darkSurface ? 'bg-white/[0.05]' : 'bg-[var(--surface-subtle)]'
                  }`}
                >
                  {pan.fields.map((field) => (
                    <div key={field.key}>
                      <label className={`mb-1 block text-[11px] font-medium ${muted}`}>
                        {field.label}
                      </label>
                      <input
                        type={field.secret ? 'password' : 'text'}
                        value={curDraft[field.key] ?? ''}
                        onChange={(e) =>
                          setDrafts((prev) => ({
                            ...prev,
                            [pan.id]: { ...curDraft, [field.key]: e.target.value },
                          }))
                        }
                        placeholder={field.placeholder}
                        className={`${inputClass(darkSurface)} font-tech`}
                      />
                    </div>
                  ))}
                  <div className="flex flex-wrap items-center gap-2 pt-1">
                    <button
                      type="button"
                      onClick={() => onSavePanAccount(pan.id, curDraft)}
                      className={
                        darkSurface
                          ? 'btn-primary-cinema h-8 rounded-full px-3.5 text-[12px] font-semibold'
                          : 'btn-primary-ui h-8 rounded-full px-3.5 text-[12px] font-semibold'
                      }
                    >
                      保存凭证
                    </button>
                    {pan.configured && (
                      <>
                        <button
                          type="button"
                          onClick={() => onVerifyPanAccount(pan.id)}
                          className={`flex h-8 items-center gap-1 rounded-full px-3.5 text-[12px] font-semibold ${
                            darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
                          }`}
                        >
                          <ShieldCheck className="h-3.5 w-3.5" />
                          <span>验证</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onRemovePanAccount(pan.id)}
                          className="h-8 rounded-full border border-[var(--danger)]/35 px-3.5 text-[12px] font-semibold text-[var(--danger)] hover:bg-[var(--danger)]/10"
                        >
                          移除
                        </button>
                      </>
                    )}
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}

export function CredentialsMountsSection({ state, darkSurface = false }: SectionProps) {
  const { mounts, onAddMount, onTestMount, onRemoveMount } = state;
  const [adding, setAdding] = useState(false);
  const [kind, setKind] = useState<'alist' | 'webdav' | 'emby' | 'pan'>('alist');
  const [name, setName] = useState('');
  const [path, setPath] = useState('');
  const [username, setUsername] = useState('');
  const muted = darkSurface ? 'text-white/60' : 'text-[var(--ink-3)]';

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || !path.trim()) return;
    onAddMount({
      name: name.trim(),
      kind,
      path: path.trim(),
      username: username.trim() || 'guest',
      count: kind === 'alist' ? 'AList 挂载就绪' : kind === 'webdav' ? 'WebDAV 目录就绪' : '媒体库连接就绪',
    });
    setName('');
    setPath('');
    setUsername('');
    setAdding(false);
  };

  return (
    <div className={cardClass(darkSurface)}>
      <div className="mb-3 flex items-center justify-between gap-2">
        <div>
          <div className="flex items-center gap-2 text-[14.5px] font-bold">
            <KeyRound className="h-4 w-4 text-[var(--accent)]" />
            <span>安全凭据与 AList / WebDAV 远程挂载</span>
          </div>
          <p className={`mt-0.5 text-[12px] ${muted}`}>
            凭据加密托管于本机安全存储，支持一键连通性检测
          </p>
        </div>
        <button
          type="button"
          onClick={() => setAdding((v) => !v)}
          className={`flex h-8.5 items-center gap-1.5 rounded-full px-3.5 text-[12px] font-semibold ${
            darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
          }`}
        >
          <Plus className="h-3.5 w-3.5" />
          <span>{adding ? '收起表单' : '新增凭据'}</span>
        </button>
      </div>

      {adding && (
        <form
          onSubmit={handleSubmit}
          className={`mb-4 space-y-2.5 rounded-[14px] p-3.5 ${
            darkSurface ? 'bg-white/[0.06]' : 'bg-[var(--surface-subtle)]'
          }`}
        >
          <div className="flex flex-wrap gap-1.5">
            {(
              [
                { id: 'alist', label: 'AList' },
                { id: 'webdav', label: 'WebDAV' },
                { id: 'emby', label: 'Emby / NAS' },
                { id: 'pan', label: '自定义令牌' },
              ] as const
            ).map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => setKind(opt.id)}
                className={`h-7.5 rounded-full px-3 text-[11.5px] font-semibold ${
                  kind === opt.id
                    ? darkSurface
                      ? 'bg-white text-[#090a0e]'
                      : 'btn-primary-ui'
                    : darkSurface
                      ? 'bg-white/10 text-white/75'
                      : 'btn-ui-subtle text-[var(--ink-2)]'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>
          <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
            <input
              type="text"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="挂载名称（如 客厅 AList）"
              className={inputClass(darkSurface)}
            />
            <input
              type="text"
              value={path}
              onChange={(e) => setPath(e.target.value)}
              placeholder="https://alist.local:5244/dav"
              className={`${inputClass(darkSurface)} font-tech`}
            />
            <input
              type="text"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="用户名 / Token"
              className={inputClass(darkSurface)}
            />
          </div>
          <button
            type="submit"
            className={
              darkSurface
                ? 'btn-primary-cinema h-8.5 rounded-full px-4 text-[12px] font-semibold'
                : 'btn-primary-ui h-8.5 rounded-full px-4 text-[12px] font-semibold'
            }
          >
            保存并挂载
          </button>
        </form>
      )}

      <div className={`divide-y ${darkSurface ? 'divide-white/10' : 'divide-[var(--hairline)]'}`}>
        {mounts.map((m) => (
          <div key={m.id} className="flex flex-wrap items-center justify-between gap-3 py-3 first:pt-1 last:pb-1">
            <div className="min-w-0 flex-1">
              <div className="flex items-center gap-2">
                <HardDrive className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                <span className="truncate text-[13.5px] font-bold">{m.name}</span>
                <span
                  className={`font-tech rounded-full px-2 py-0.5 text-[10.5px] font-semibold ${
                    m.ok ? 'bg-[var(--ok)]/16 text-[var(--ok)]' : 'bg-[var(--warn)]/16 text-[var(--warn)]'
                  }`}
                >
                  {m.st}
                </span>
              </div>
              <div className={`font-tech mt-0.5 truncate text-[11.5px] ${muted}`}>
                {m.path} · {m.count}
              </div>
            </div>
            <div className="flex shrink-0 items-center gap-1.5">
              <button
                type="button"
                onClick={() => onTestMount(m.id)}
                className={`h-8 rounded-full px-3 text-[11.5px] font-semibold ${
                  darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
                }`}
              >
                检测凭据
              </button>
              <button
                type="button"
                onClick={() => onRemoveMount(m.id)}
                aria-label={`移除 ${m.name}`}
                className="flex h-8 w-8 items-center justify-center rounded-full border border-[var(--danger)]/30 text-[var(--danger)] hover:bg-[var(--danger)]/10"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

export function BackupRestoreSection({ state, darkSurface = false }: SectionProps) {
  const { onExportBackupJson, onRestoreBackupJson, onNotify } = state;
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [jsonText, setJsonText] = useState('');
  const [overwrite, setOverwrite] = useState(true);
  const muted = darkSurface ? 'text-white/60' : 'text-[var(--ink-3)]';

  const handleExport = () => {
    const json = onExportBackupJson();
    setJsonText(json);
    setDrawerOpen(true);
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(json).catch(() => {});
    }
    onNotify('已导出本地备份 JSON 到剪贴板');
  };

  const handleRestore = () => {
    const res = onRestoreBackupJson(jsonText, overwrite);
    onNotify(res.message);
    if (res.ok) setDrawerOpen(false);
  };

  return (
    <div className={cardClass(darkSurface)}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <div className="text-[14.5px] font-bold">本地数据备份与恢复</div>
          <p className={`mt-0.5 text-[12px] ${muted}`}>
            导出或恢复收藏片单、多仓偏好、TMDB 地区与播放设置（Schema v2 JSON）
          </p>
        </div>
      </div>

      <div className="mt-3.5 flex flex-wrap items-center gap-2">
        <button
          type="button"
          onClick={handleExport}
          className={`flex h-9 items-center gap-1.5 rounded-full px-4 text-[12.5px] font-semibold ${
            darkSurface ? 'btn-primary-cinema' : 'btn-primary-ui'
          }`}
        >
          <Download className="h-3.5 w-3.5" />
          <span>导出到剪贴板</span>
        </button>
        <button
          type="button"
          onClick={() => {
            if (!jsonText) setJsonText(onExportBackupJson());
            setDrawerOpen(true);
          }}
          className={`flex h-9 items-center gap-1.5 rounded-full px-4 text-[12.5px] font-semibold ${
            darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
          }`}
        >
          <Upload className="h-3.5 w-3.5" />
          <span>{drawerOpen ? '收起 JSON 面板' : '粘贴 JSON 恢复'}</span>
        </button>
      </div>

      {drawerOpen && (
        <div className="mt-3.5 space-y-3">
          <textarea
            rows={5}
            value={jsonText}
            onChange={(e) => setJsonText(e.target.value)}
            placeholder='{"schemaVersion": 2, "favorites": ["autumn"], ...}'
            className={`font-tech w-full rounded-[12px] border p-3 text-[11.5px] focus:outline-none ${
              darkSurface
                ? 'border-white/18 bg-black/40 text-white focus:border-[#7ae2ec]'
                : 'border-[var(--hairline-strong)] bg-[var(--surface-elevated)] text-[var(--ink-1)] focus:border-[var(--accent)]'
            }`}
          />
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2.5 text-[12.5px]">
              <AppleSwitch
                checked={overwrite}
                onChange={setOverwrite}
                ariaLabel="覆盖已有记录"
                size="sm"
              />
              <span>覆盖已有收藏与偏好记录</span>
            </div>
            <button
              type="button"
              onClick={handleRestore}
              className={
                darkSurface
                  ? 'btn-primary-cinema h-8.5 rounded-full px-4 text-[12px] font-semibold'
                  : 'btn-primary-ui h-8.5 rounded-full px-4 text-[12px] font-semibold'
              }
            >
              立即解析并恢复
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

export function AppUpdateSection({ state, darkSurface = false }: SectionProps) {
  const { appUpdate, onCheckAppUpdate, onStartAppDownload, onUpdateAppChannelUrl, onNotify } = state;
  const [showSourceCfg, setShowSourceCfg] = useState(false);
  const [urlDraft, setUrlDraft] = useState(appUpdate.updateUrl);
  const muted = darkSurface ? 'text-white/60' : 'text-[var(--ink-3)]';

  return (
    <div className={cardClass(darkSurface)}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex flex-wrap items-center gap-2 text-[14.5px] font-bold">
            <span>应用在线更新</span>
            <span className="font-tech rounded-full bg-[var(--accent-soft)] px-2.5 py-0.5 text-[11px] font-semibold text-[var(--accent)]">
              当前 v{appUpdate.currentVersion}
            </span>
          </div>
          <p className={`mt-0.5 text-[12px] ${muted}`}>
            官方签名安装包 · 自动执行 SHA-256 完整性校验
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setShowSourceCfg((v) => !v)}
            className={`h-8.5 rounded-full px-3 text-[12px] font-medium ${
              darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
            }`}
          >
            更新源设置
          </button>
          <button
            type="button"
            onClick={onCheckAppUpdate}
            disabled={appUpdate.status === 'checking' || appUpdate.status === 'downloading'}
            className={`flex h-8.5 items-center gap-1.5 rounded-full px-4 text-[12px] font-semibold disabled:opacity-50 ${
              darkSurface ? 'btn-primary-cinema' : 'btn-primary-ui'
            }`}
          >
            <RefreshCw className={`h-3.5 w-3.5 ${appUpdate.status === 'checking' ? 'animate-spin' : ''}`} />
            <span>{appUpdate.status === 'checking' ? '检查中…' : '检查更新'}</span>
          </button>
        </div>
      </div>

      {showSourceCfg && (
        <div className="mt-3 flex items-center gap-2">
          <input
            type="text"
            value={urlDraft}
            onChange={(e) => setUrlDraft(e.target.value)}
            className={`${inputClass(darkSurface)} flex-1 font-tech`}
          />
          <button
            type="button"
            onClick={() => {
              onUpdateAppChannelUrl(urlDraft);
              setShowSourceCfg(false);
            }}
            className={`h-9 shrink-0 rounded-full px-3.5 text-[12px] font-semibold ${
              darkSurface ? 'btn-cinema-frosted' : 'btn-ui-subtle'
            }`}
          >
            保存地址
          </button>
        </div>
      )}

      {(appUpdate.status === 'available' ||
        appUpdate.status === 'downloading' ||
        appUpdate.status === 'verifying' ||
        appUpdate.status === 'ready') && (
        <div
          className={`mt-3.5 rounded-[14px] p-4 ${
            darkSurface ? 'bg-white/[0.06]' : 'bg-[var(--surface-subtle)]'
          }`}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="text-[13.5px] font-bold">
              发现新版本 v{appUpdate.latestVersion}
            </span>
            <span className="font-tech text-[11px] text-[var(--ok)]">
              {appUpdate.status === 'ready'
                ? 'SHA-256 校验通过'
                : appUpdate.status === 'verifying'
                  ? '正在校验 SHA-256…'
                  : appUpdate.status === 'downloading'
                    ? `下载中 ${appUpdate.progressPct}%`
                    : '稳定通道'}
            </span>
          </div>
          <ul className={`mt-2 space-y-1 text-[12px] ${muted}`}>
            {appUpdate.releaseNotes.map((line) => (
              <li key={line} className="flex items-start gap-1.5">
                <Check className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                <span>{line}</span>
              </li>
            ))}
          </ul>

          {(appUpdate.status === 'downloading' || appUpdate.status === 'verifying' || appUpdate.status === 'ready') && (
            <div className="mt-3 h-2 w-full overflow-hidden rounded-full bg-[var(--hairline)]">
              <div
                className="prism-progress h-full transition-[width] duration-200"
                style={{ width: `${appUpdate.progressPct}%` }}
              />
            </div>
          )}

          <div className="mt-3 flex items-center justify-between gap-2">
            <span className={`font-tech truncate text-[10.5px] ${muted}`}>
              SHA-256: {appUpdate.sha256.slice(0, 24)}…
            </span>
            {appUpdate.status === 'available' && (
              <button
                type="button"
                onClick={onStartAppDownload}
                className={
                  darkSurface
                    ? 'btn-primary-cinema h-8.5 shrink-0 rounded-full px-4 text-[12px] font-semibold'
                    : 'btn-primary-ui h-8.5 shrink-0 rounded-full px-4 text-[12px] font-semibold'
                }
              >
                下载更新包
              </button>
            )}
            {appUpdate.status === 'ready' && (
              <button
                type="button"
                onClick={() => onNotify(`已准备安装 v${appUpdate.latestVersion}，即将重启应用`)}
                className={
                  darkSurface
                    ? 'btn-primary-cinema h-8.5 shrink-0 rounded-full px-4 text-[12px] font-semibold'
                    : 'btn-primary-ui h-8.5 shrink-0 rounded-full px-4 text-[12px] font-semibold'
                }
              >
                立即安装并重启
              </button>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
