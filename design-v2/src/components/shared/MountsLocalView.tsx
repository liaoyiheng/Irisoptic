import { useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Activity,
  Captions,
  FolderOpen,
  HardDrive,
  Play,
  Plus,
  Server,
  Trash2,
  X,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { MountItem } from '../../types/iris';

interface MountsLocalViewProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

const MOUNT_PROTOCOLS: MountItem['protocol'][] = ['WebDAV', 'AList', 'SMB'];

function renderMountStatus(mount: MountItem) {
  if (mount.status === 'checking') {
    return (
      <span className="tabular-nums rounded-[var(--radius-control)] bg-[var(--info-soft)] px-2 py-0.5 text-[13px] text-[var(--info)]">
        探测中
      </span>
    );
  }
  if (mount.status === 'error') {
    return (
      <span className="tabular-nums rounded-[var(--radius-control)] bg-[var(--err-soft)] px-2 py-0.5 text-[13px] text-[var(--err)]">
        连接超时
      </span>
    );
  }
  return (
    <span className="tabular-nums rounded-[var(--radius-control)] bg-[var(--ok-soft)] px-2 py-0.5 text-[13px] text-[var(--ok)]">
      {mount.latencyMs ?? 12} ms · 在线
    </span>
  );
}

export function MountsLocalView({ store, mode }: MountsLocalViewProps) {
  const {
    mounts,
    addMount,
    deleteMount,
    probeMount,
    localMedia,
    startLocalPlayback,
    notify,
  } = store;

  const [activeSegment, setActiveSegment] = useState<'mounts' | 'local'>('mounts');
  const [showAddForm, setShowAddForm] = useState(false);
  const [protocol, setProtocol] = useState<MountItem['protocol']>('WebDAV');
  const [mountName, setMountName] = useState('');
  const [mountEndpoint, setMountEndpoint] = useState('');
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const isPhone = mode === 'phone';
  const isTv = mode === 'tv';

  const handleAddSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const endpoint = mountEndpoint.trim();
    if (!endpoint) {
      notify('请填写挂载服务地址');
      return;
    }
    addMount({
      name: mountName.trim() || `${protocol} 媒体挂载`,
      protocol,
      endpoint,
    });
    setMountName('');
    setMountEndpoint('');
    setShowAddForm(false);
  };

  const handlePickLocalFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) {
      notify(`已载入本地文件「${file.name}」，即将启动硬解播放`);
      if (localMedia[0]) {
        startLocalPlayback(localMedia[0].id);
      }
      e.target.value = '';
    }
  };

  const mountsPanel = (
    <div className="lg-surface rounded-[var(--radius-card)] overflow-hidden divide-y divide-[var(--hairline)]">
      <div className="p-4 flex items-center justify-between gap-3">
        <div className="flex items-center gap-2.5 min-w-0">
          <Server className="h-4 w-4 text-[var(--fg-2)] shrink-0" />
          <div className="min-w-0">
            <h2 className="text-[15px] font-semibold text-[var(--fg-1)] truncate">
              WebDAV / AList / SMB 挂载
            </h2>
            <p className="text-[13px] text-[var(--fg-3)] tabular-nums">
              已配置 {mounts.length} 个远程媒体目录
            </p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => setShowAddForm((v) => !v)}
          className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-pill)] border border-[var(--hairline)] bg-[var(--subtle)] hover:bg-[var(--hover)] px-3 py-1.5 text-[13px] font-medium text-[var(--fg-1)] shrink-0 cursor-pointer transition-colors`}
        >
          {showAddForm ? (
            <>
              <X className="h-3.5 w-3.5" />
              <span>收起</span>
            </>
          ) : (
            <>
              <Plus className="h-3.5 w-3.5" />
              <span>新增挂载</span>
            </>
          )}
        </button>
      </div>

      <AnimatePresence initial={false}>
        {showAddForm && (
          <motion.form
            initial={{ opacity: 0, height: 0 }}
            animate={{ opacity: 1, height: 'auto' }}
            exit={{ opacity: 0, height: 0 }}
            transition={{ duration: 0.2 }}
            onSubmit={handleAddSubmit}
            className="overflow-hidden bg-[var(--subtle)]"
          >
            <div className="p-4 space-y-3">
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-[13px] text-[var(--fg-3)]">协议类型</span>
                {MOUNT_PROTOCOLS.map((proto) => {
                  const selected = proto === protocol;
                  return (
                    <button
                      key={proto}
                      type="button"
                      onClick={() => setProtocol(proto)}
                      className={`lg-press-sm rounded-[var(--radius-pill)] px-3 py-1 text-[13px] cursor-pointer transition-colors ${
                        selected
                          ? 'bg-[var(--accent)] text-white font-medium'
                          : 'border border-[var(--hairline)] bg-[var(--bg-elev)] text-[var(--fg-2)] hover:text-[var(--fg-1)]'
                      }`}
                    >
                      {proto}
                    </button>
                  );
                })}
              </div>

              <div className="space-y-2">
                <input
                  type="text"
                  value={mountName}
                  onChange={(e) => setMountName(e.target.value)}
                  placeholder="挂载名称（如 客厅群晖 AList）"
                  className="w-full rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--bg-elev)] px-3 py-2 text-[13px] text-[var(--fg-1)] placeholder:text-[var(--fg-3)] outline-none focus:border-[var(--accent)]"
                />
                <input
                  type="text"
                  value={mountEndpoint}
                  onChange={(e) => setMountEndpoint(e.target.value)}
                  placeholder={
                    protocol === 'SMB'
                      ? 'smb://192.168.10.18/Media'
                      : 'http://192.168.10.18:5244/dav'
                  }
                  className="w-full rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--bg-elev)] px-3 py-2 text-[13px] text-[var(--fg-1)] placeholder:text-[var(--fg-3)] outline-none focus:border-[var(--accent)]"
                />
              </div>

              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setShowAddForm(false)}
                  className="lg-press-sm rounded-[var(--radius-control)] px-3 py-1.5 text-[13px] text-[var(--fg-2)] hover:bg-[var(--hover)] cursor-pointer transition-colors"
                >
                  取消
                </button>
                <button
                  type="submit"
                  className="lg-press-sm rounded-[var(--radius-control)] bg-[var(--accent)] hover:bg-[var(--accent-hover)] px-3.5 py-1.5 text-[13px] font-medium text-white cursor-pointer transition-colors"
                >
                  添加并探测
                </button>
              </div>
            </div>
          </motion.form>
        )}
      </AnimatePresence>

      <div className="divide-y divide-[var(--hairline)]">
        {mounts.map((mount) => (
          <div
            key={mount.id}
            className="p-4 flex flex-col gap-3 hover:bg-[var(--subtle)] transition-colors"
          >
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="min-w-0 space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="text-[15px] font-medium text-[var(--fg-1)]">
                    {mount.name}
                  </span>
                  <span className="rounded-[var(--radius-control)] bg-[var(--sel-pill)] px-2 py-0.5 text-[13px] text-[var(--fg-2)]">
                    {mount.protocol}
                  </span>
                </div>
                <div className="text-[13px] text-[var(--fg-3)] break-all">
                  {mount.endpoint}
                </div>
              </div>
              {renderMountStatus(mount)}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="tabular-nums text-[13px] text-[var(--fg-2)]">
                索引媒体：{mount.itemCount} 项
              </span>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => probeMount(mount.id)}
                  className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--subtle)] hover:bg-[var(--hover)] px-2.5 py-1 text-[13px] text-[var(--fg-1)] cursor-pointer transition-colors`}
                >
                  <Activity className="h-3.5 w-3.5" />
                  <span>测速探测</span>
                </button>
                <button
                  type="button"
                  onClick={() => deleteMount(mount.id)}
                  className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1 rounded-[var(--radius-control)] border border-[var(--hairline)] px-2.5 py-1 text-[13px] text-[var(--fg-3)] hover:text-[var(--err)] hover:bg-[var(--err-soft)] cursor-pointer transition-colors`}
                >
                  <Trash2 className="h-3.5 w-3.5" />
                  <span>删除</span>
                </button>
              </div>
            </div>
          </div>
        ))}
        {mounts.length === 0 && (
          <div className="p-6 text-center text-[15px] text-[var(--fg-3)]">
            暂无网络挂载点，点击右上角「新增挂载」即可接入私有云或 NAS。
          </div>
        )}
      </div>
    </div>
  );

  const localPanel = (
    <div className="lg-surface rounded-[var(--radius-card)] overflow-hidden divide-y divide-[var(--hairline)]">
      <div className="p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5 min-w-0">
          <HardDrive className="h-4 w-4 text-[var(--fg-2)] shrink-0" />
          <div className="min-w-0">
            <h2 className="text-[15px] font-semibold text-[var(--fg-1)] truncate">
              本地媒体库
            </h2>
            <p className="text-[13px] text-[var(--fg-3)] tabular-nums">
              已索引 {localMedia.length} 个音视频文件 · 支持外挂字幕自动挂载
            </p>
          </div>
        </div>

        <div>
          <input
            ref={fileInputRef}
            type="file"
            accept="video/*,audio/*,.mkv,.ts,.mp4,.mov"
            onChange={handlePickLocalFile}
            className="hidden"
          />
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center gap-1.5 rounded-[var(--radius-pill)] bg-[var(--accent)] hover:bg-[var(--accent-hover)] px-3.5 py-1.5 text-[13px] font-medium text-white cursor-pointer transition-colors`}
          >
            <FolderOpen className="h-3.5 w-3.5" />
            <span>打开本地文件</span>
          </button>
        </div>
      </div>

      <div className="divide-y divide-[var(--hairline)]">
        {localMedia.map((item) => (
          <div
            key={item.id}
            role="button"
            tabIndex={0}
            onClick={() => startLocalPlayback(item.id)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                startLocalPlayback(item.id);
              }
            }}
            className={`${isTv ? 'lg-tv-focusable' : ''} p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-4 hover:bg-[var(--subtle)] cursor-pointer transition-colors`}
          >
            <div className="flex items-center gap-3.5 min-w-0">
              <div className="h-16 w-28 overflow-hidden rounded-[var(--radius-control)] border border-[var(--hairline)] bg-[var(--bg-elev)] shrink-0">
                <img
                  src={item.preview}
                  alt={item.name}
                  className="h-full w-full object-cover"
                />
              </div>

              <div className="min-w-0 space-y-1">
                <div className="text-[15px] font-medium text-[var(--fg-1)] truncate">
                  {item.name}
                </div>
                <div className="text-[13px] text-[var(--fg-3)] truncate">
                  {item.folder}
                </div>
                <div className="flex flex-wrap items-center gap-2 text-[13px] text-[var(--fg-2)]">
                  <span className="tabular-nums">{item.sizeLabel}</span>
                  <span>·</span>
                  <span className="tabular-nums">{item.durationLabel}</span>
                  <span>·</span>
                  <span>{item.codec}</span>
                  {item.hasSub && (
                    <>
                      <span>·</span>
                      <span className="inline-flex items-center gap-1 text-[var(--ok)]">
                        <Captions className="h-3.5 w-3.5" />
                        <span>已匹配外挂字幕</span>
                      </span>
                    </>
                  )}
                </div>
              </div>
            </div>

            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                startLocalPlayback(item.id);
              }}
              className={`lg-press-sm ${isTv ? 'lg-tv-focusable' : ''} inline-flex items-center justify-center gap-1.5 rounded-[var(--radius-pill)] border border-[var(--hairline)] bg-[var(--sel-pill)] hover:bg-[var(--hover)] px-3.5 py-1.5 text-[13px] font-medium text-[var(--fg-1)] shrink-0 cursor-pointer transition-colors`}
            >
              <Play className="h-3.5 w-3.5 fill-current" />
              <span>立即播放</span>
            </button>
          </div>
        ))}
      </div>
    </div>
  );

  return (
    <section className="w-full space-y-4">
      {/* Segmented switcher on compact / phone / narrow screens */}
      <div className={isPhone ? 'flex' : 'flex lg:hidden'}>
        <div className="lg-surface inline-flex rounded-[var(--radius-pill)] p-1 gap-1">
          <button
            type="button"
            onClick={() => setActiveSegment('mounts')}
            className={`lg-press-sm rounded-[var(--radius-pill)] px-4 py-1.5 text-[13px] font-medium cursor-pointer transition-colors ${
              activeSegment === 'mounts'
                ? 'bg-[var(--sel-pill)] text-[var(--fg-1)]'
                : 'text-[var(--fg-3)] hover:text-[var(--fg-1)]'
            }`}
          >
            WebDAV / AList 挂载
          </button>
          <button
            type="button"
            onClick={() => setActiveSegment('local')}
            className={`lg-press-sm rounded-[var(--radius-pill)] px-4 py-1.5 text-[13px] font-medium cursor-pointer transition-colors ${
              activeSegment === 'local'
                ? 'bg-[var(--sel-pill)] text-[var(--fg-1)]'
                : 'text-[var(--fg-3)] hover:text-[var(--fg-1)]'
            }`}
          >
            本地媒体库
          </button>
        </div>
      </div>

      {isPhone ? (
        activeSegment === 'mounts' ? mountsPanel : localPanel
      ) : (
        <>
          <div className="block lg:hidden">
            {activeSegment === 'mounts' ? mountsPanel : localPanel}
          </div>
          <div className="hidden lg:grid lg:grid-cols-12 gap-5 items-start">
            <div className="lg:col-span-5">{mountsPanel}</div>
            <div className="lg:col-span-7">{localPanel}</div>
          </div>
        </>
      )}
    </section>
  );
}
