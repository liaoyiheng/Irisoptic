import { useEffect, useState } from 'react';
import { CheckCircle2, RefreshCw, Smartphone, X } from 'lucide-react';
import type { PanAccountState, PanProviderId } from '../../lib/tvboxLogic';
import { QrMatrix } from '../shared/AppleSwitch';

interface PanQrLoginModalProps {
  provider: PanAccountState | null;
  onSuccess: (id: PanProviderId, accountLabel: string, tokenValue: string) => void;
  onClose: () => void;
}

export function PanQrLoginModal({ provider, onSuccess, onClose }: PanQrLoginModalProps) {
  const [step, setStep] = useState<'waiting' | 'scanned' | 'done'>('waiting');
  const [qrNonce, setQrNonce] = useState(1);

  const providerId = provider?.id ?? null;

  useEffect(() => {
    if (!providerId) return;
    setStep('waiting');
    setQrNonce((n) => n + 1);
  }, [providerId]);

  if (!provider) return null;

  const handleSimulateConfirm = () => {
    setStep('scanned');
    window.setTimeout(() => {
      setStep('done');
      const generatedLabel =
        provider.id === 'aliyun'
          ? 'iris_ali_vip (已续签)'
          : provider.id === 'quark'
            ? 'Sky_138****21 (SVIP)'
            : `iris_${provider.id}_user`;
      const tokenValue = `qr_session_${provider.id}_${Date.now().toString(36)}`;
      onSuccess(provider.id, generatedLabel, tokenValue);
    }, 520);
  };

  return (
    <div
      onClick={onClose}
      className="animate-overlay-in absolute inset-0 z-[65] flex items-center justify-center bg-black/68 p-4"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label={`${provider.name} 扫码登录`}
        className="animate-sheet-in surface-sheet w-[410px] max-w-full overflow-hidden rounded-[22px] text-[var(--ink-1)]"
      >
        <div className="flex items-center justify-between border-b border-[var(--hairline)] px-5 py-4">
          <div className="min-w-0">
            <h3 className="truncate text-[16px] font-bold">{provider.name} · 扫码登录</h3>
            <p className="mt-0.5 truncate text-[12px] text-[var(--ink-3)]">
              请使用 {provider.name} 官方 App 扫描二维码完成授权
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭扫码登录"
            className="btn-ui-subtle flex h-8 w-8 shrink-0 items-center justify-center rounded-full"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="flex flex-col items-center px-6 py-6 text-center">
          {step === 'done' ? (
            <div className="flex flex-col items-center py-4">
              <CheckCircle2 className="h-14 w-14 text-[var(--ok)]" />
              <div className="mt-3 text-[16px] font-bold">授权成功并已安全写入</div>
              <p className="mt-1 text-[12.5px] text-[var(--ink-3)]">
                凭证已同步至本机 Rust 密钥库，关联站源可立即直连播放
              </p>
              <button
                type="button"
                onClick={onClose}
                className="btn-primary-ui mt-5 h-10 rounded-full px-7 text-[13px] font-semibold"
              >
                完成返回
              </button>
            </div>
          ) : (
            <>
              <div className="relative">
                <QrMatrix
                  seedText={`irisoptic://pan-qr/${provider.id}/${qrNonce}`}
                  size={182}
                />
                {step === 'scanned' && (
                  <div className="absolute inset-0 flex flex-col items-center justify-center rounded-[14px] bg-black/75 text-white backdrop-blur-xs">
                    <Smartphone className="h-7 w-7 text-[#7ae2ec]" />
                    <span className="mt-2 text-[12.5px] font-semibold">正在确认手机端授权…</span>
                  </div>
                )}
              </div>

              <div className="mt-4 flex items-center gap-2 text-[12.5px] text-[var(--ink-2)]">
                <span className="h-2 w-2 rounded-full bg-[var(--accent)]" />
                <span>
                  {step === 'scanned' ? '已扫码，正在写入 Cookie/Token…' : '二维码有效 · 等待扫码'}
                </span>
              </div>

              <div className="mt-5 flex w-full items-center gap-2.5">
                <button
                  type="button"
                  onClick={() => setQrNonce((n) => n + 1)}
                  className="btn-ui-subtle flex h-10 flex-1 items-center justify-center gap-1.5 rounded-full text-[12.5px] font-semibold"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  <span>刷新二维码</span>
                </button>
                <button
                  type="button"
                  onClick={handleSimulateConfirm}
                  disabled={step === 'scanned'}
                  className="btn-primary-ui flex h-10 flex-[1.4] items-center justify-center gap-1.5 rounded-full text-[12.5px] font-semibold disabled:opacity-50"
                >
                  <Smartphone className="h-3.5 w-3.5" />
                  <span>模拟手机扫码确认</span>
                </button>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
