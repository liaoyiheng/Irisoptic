import { useState } from 'react';
import {
  CheckCircle2,
  Clock,
  KeyRound,
  LogOut,
  QrCode,
  RefreshCw,
  ShieldCheck,
  Trash2,
  XCircle,
} from 'lucide-react';
import type { IrisStore } from '../../state/useIrisStore';
import type { PanAccount, PanAuthStatus } from '../../types/iris';

interface PanAccountsSectionProps {
  store: IrisStore;
  mode: 'tv' | 'desktop' | 'tablet' | 'phone';
}

const STATUS_META: Record<
  PanAuthStatus,
  { label: string; color: string; bg: string; icon: typeof CheckCircle2 }
> = {
  valid: {
    label: '有效',
    color: 'var(--ok)',
    bg: 'var(--ok-soft)',
    icon: CheckCircle2,
  },
  pending: {
    label: '待确认',
    color: 'var(--warn)',
    bg: 'var(--warn-soft)',
    icon: Clock,
  },
  expired: {
    label: '已失效',
    color: 'var(--err)',
    bg: 'var(--err-soft)',
    icon: XCircle,
  },
  checking: {
    label: '检查中',
    color: 'var(--info)',
    bg: 'var(--info-soft)',
    icon: RefreshCw,
  },
  unlinked: {
    label: '未登录',
    color: 'var(--fg-3)',
    bg: 'var(--subtle)',
    icon: KeyRound,
  },
};

export function PanAccountsSection({ store, mode }: PanAccountsSectionProps) {
  const [editingId, setEditingId] = useState<PanAccount['id'] | null>(null);
  const [credentialInput, setCredentialInput] = useState('');
  const [accountAliasInput, setAccountAliasInput] = useState('');

  const totalCacheMb = store.panAccounts.reduce((acc, item) => acc + item.tempCacheMb, 0);
  const validCount = store.panAccounts.filter((item) => item.status === 'valid').length;
  const isTv = mode === 'tv';
  const isPhone = mode === 'phone';
  const focusCls = isTv ? 'lg-tv-focusable' : '';

  const openCredentialEditor = (account: PanAccount) => {
    if (editingId === account.id) {
      setEditingId(null);
      setCredentialInput('');
      setAccountAliasInput('');
      return;
    }
    setEditingId(account.id);
    setAccountAliasInput(account.accountLabel ?? '');
    setCredentialInput('');
  };

  const handleSaveCredential = (account: PanAccount) => {
    const label = accountAliasInput.trim() || `${account.name}已授权`;
    store.savePanCredential(account.id, label);
    setEditingId(null);
    setCredentialInput('');
    setAccountAliasInput('');
  };

  return (
    <section className="flex flex-col gap-5">
      <div
        className="flex flex-wrap items-center justify-between gap-3 pb-4"
        style={{ borderBottom: '1px solid var(--hairline)' }}
      >
        <div className="flex items-start gap-3">
          <ShieldCheck
            size={20}
            className="mt-0.5 shrink-0"
            style={{ color: 'var(--ok)' }}
          />
          <div className="flex flex-col gap-1">
            <div className="flex flex-wrap items-center gap-2.5">
              <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>
                九大网盘账号与授权中心
              </span>
              <span
                className="tabular-nums rounded-full px-2.5 py-0.5 text-[13px] font-medium"
                style={{ backgroundColor: 'var(--ok-soft)', color: 'var(--ok)' }}
              >
                {validCount} / {store.panAccounts.length} 有效
              </span>
            </div>
            <p className="text-[13px] leading-relaxed" style={{ color: 'var(--fg-2)' }}>
              所有网盘 Token 与 Cookie 凭据仅加密存放于本机安全存储（Keychain / Credential Vault），不会写入多仓配置、运行日志或脱敏备份文件。
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={() => store.clearPanTempCache()}
          disabled={totalCacheMb === 0}
          className={`lg-press ${focusCls} inline-flex items-center gap-2 rounded-full px-3.5 py-2 text-[13px] font-medium transition-colors disabled:opacity-45`}
          style={{
            backgroundColor: 'var(--subtle)',
            color: 'var(--fg-1)',
            border: '1px solid var(--hairline)',
          }}
        >
          <Trash2 size={14} />
          <span className="tabular-nums">清理全部缓存 ({totalCacheMb} MB)</span>
        </button>
      </div>

      <div className="flex flex-col">
        {store.panAccounts.map((acc, idx) => {
          const meta = STATUS_META[acc.status];
          const StatusIcon = meta.icon;
          const isEditing = editingId === acc.id;
          const isLast = idx === store.panAccounts.length - 1;

          return (
            <div
              key={acc.id}
              className="flex flex-col py-4"
              style={{
                borderBottom: isLast ? 'none' : '1px solid var(--hairline)',
              }}
            >
              <div
                className={`flex ${
                  isPhone ? 'flex-col items-start gap-3' : 'flex-wrap items-center justify-between gap-4'
                }`}
              >
                <div className="flex min-w-0 flex-1 flex-col gap-1">
                  <div className="flex flex-wrap items-center gap-2.5">
                    <span className="text-[15px] font-semibold" style={{ color: 'var(--fg-1)' }}>
                      {acc.name}
                    </span>
                    <span
                      className="inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-[13px] font-medium"
                      style={{ backgroundColor: meta.bg, color: meta.color }}
                    >
                      <StatusIcon
                        size={13}
                        className={acc.status === 'checking' ? 'animate-spin' : undefined}
                      />
                      <span>{meta.label}</span>
                    </span>
                    <span
                      className="rounded-full px-2 py-0.5 text-[13px]"
                      style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-3)' }}
                    >
                      {acc.supportsQr ? '支持扫码与凭据' : '凭据接入'}
                    </span>
                  </div>

                  <div
                    className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[13px]"
                    style={{ color: 'var(--fg-2)' }}
                  >
                    <span>
                      账号标识：
                      <strong className="font-medium" style={{ color: 'var(--fg-1)' }}>
                        {acc.accountLabel || '未绑定'}
                      </strong>
                    </span>
                    <span className="tabular-nums" style={{ color: 'var(--fg-3)' }}>
                      上次检查：{acc.lastChecked}
                    </span>
                    <span className="tabular-nums" style={{ color: 'var(--fg-3)' }}>
                      临时缓存：{acc.tempCacheMb} MB
                    </span>
                  </div>

                  {acc.note && (
                    <p className="text-[13px]" style={{ color: 'var(--fg-3)' }}>
                      {acc.note}
                    </p>
                  )}
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  {acc.supportsQr && (
                    <button
                      type="button"
                      onClick={() => store.startPanQrLogin(acc.id)}
                      className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-[13px] font-medium transition-colors`}
                      style={{
                        backgroundColor: 'var(--accent-soft)',
                        color: 'var(--accent)',
                        border: '1px solid transparent',
                      }}
                    >
                      <QrCode size={14} />
                      <span>{acc.status === 'unlinked' ? '扫码登录' : '重新扫码'}</span>
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() => openCredentialEditor(acc)}
                    className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors`}
                    style={{
                      backgroundColor: isEditing ? 'var(--sel-pill)' : 'var(--subtle)',
                      color: 'var(--fg-1)',
                      border: '1px solid var(--hairline)',
                    }}
                  >
                    <KeyRound size={14} />
                    <span>凭据配置</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => store.checkPanSession(acc.id)}
                    disabled={acc.status === 'checking'}
                    className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors disabled:opacity-50`}
                    style={{
                      backgroundColor: 'var(--subtle)',
                      color: 'var(--fg-2)',
                      border: '1px solid var(--hairline)',
                    }}
                  >
                    <RefreshCw size={14} className={acc.status === 'checking' ? 'animate-spin' : undefined} />
                    <span>立即检查</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => store.clearPanTempCache(acc.id)}
                    disabled={acc.tempCacheMb === 0}
                    className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors disabled:opacity-40`}
                    style={{
                      backgroundColor: 'var(--subtle)',
                      color: 'var(--fg-2)',
                      border: '1px solid var(--hairline)',
                    }}
                  >
                    <Trash2 size={14} />
                    <span>清缓存</span>
                  </button>

                  {acc.status !== 'unlinked' && (
                    <button
                      type="button"
                      onClick={() => store.logoutPanAccount(acc.id)}
                      className={`lg-press ${focusCls} inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[13px] font-medium transition-colors`}
                      style={{
                        backgroundColor: 'var(--err-soft)',
                        color: 'var(--err)',
                      }}
                    >
                      <LogOut size={14} />
                      <span>退出</span>
                    </button>
                  )}
                </div>
              </div>

              {isEditing && (
                <div
                  className="mt-3 flex flex-col gap-3 pt-3"
                  style={{ borderTop: '1px dashed var(--hairline)' }}
                >
                  <div className={`grid gap-3 ${isPhone ? 'grid-cols-1' : 'grid-cols-2'}`}>
                    <label className="flex flex-col gap-1.5">
                      <span className="text-[13px] font-medium" style={{ color: 'var(--fg-2)' }}>
                        账号展示备注（可用于多端识别）
                      </span>
                      <input
                        type="text"
                        value={accountAliasInput}
                        onChange={(e) => setAccountAliasInput(e.target.value)}
                        placeholder={`例如：${acc.name}主号`}
                        className="rounded-[10px] px-3 py-2 text-[14px] outline-none transition-colors"
                        style={{
                          backgroundColor: 'var(--subtle)',
                          color: 'var(--fg-1)',
                          border: '1px solid var(--hairline)',
                        }}
                      />
                    </label>

                    <label className="flex flex-col gap-1.5">
                      <span className="text-[13px] font-medium" style={{ color: 'var(--fg-2)' }}>
                        Token / Cookie 凭据（仅存本机安全区）
                      </span>
                      <input
                        type="password"
                        value={credentialInput}
                        onChange={(e) => setCredentialInput(e.target.value)}
                        placeholder="粘贴 Refresh Token 或 Cookie 字符串"
                        className="rounded-[10px] px-3 py-2 text-[14px] outline-none transition-colors"
                        style={{
                          backgroundColor: 'var(--subtle)',
                          color: 'var(--fg-1)',
                          border: '1px solid var(--hairline)',
                        }}
                      />
                    </label>
                  </div>

                  <div className="flex flex-wrap items-center justify-end gap-2">
                    <button
                      type="button"
                      onClick={() => setEditingId(null)}
                      className="lg-press rounded-full px-3.5 py-1.5 text-[13px] font-medium transition-colors"
                      style={{ backgroundColor: 'var(--subtle)', color: 'var(--fg-2)' }}
                    >
                      取消
                    </button>
                    <button
                      type="button"
                      onClick={() => handleSaveCredential(acc)}
                      className="lg-press rounded-full px-4 py-1.5 text-[13px] font-semibold transition-colors"
                      style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
                    >
                      保存并校验凭据
                    </button>
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </div>
    </section>
  );
}
