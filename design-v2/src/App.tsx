import { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { useIrisStore } from './state/useIrisStore';
import type { PlatformId } from './types/iris';
import { PrototypeStageBar } from './components/stage/PrototypeStageBar';
import { ContextMenuPopover, LiquidToast } from './components/glass/GlassPrimitives';
import {
  AppUpdateModal,
  BackupRestoreModal,
  CommandPaletteModal,
  PanQrLoginModal,
  RepoSiteModal,
} from './components/overlays/SystemModals';
import { DesktopShell } from './shells/DesktopShell';
import { MobileTabletShell } from './shells/MobileTabletShell';
import { TvShell } from './shells/TvShell';

const FRAME_SPECS: Record<PlatformId, { w: number; h: number; radius: number }> = {
  tv: { w: 1920, h: 1080, radius: 18 },
  desktop: { w: 1440, h: 900, radius: 18 },
  'tablet-land': { w: 1194, h: 834, radius: 28 },
  'tablet-port': { w: 834, h: 1194, radius: 28 },
  'phone-port': { w: 393, h: 852, radius: 44 },
  'phone-land': { w: 852, h: 393, radius: 44 },
};

export default function App() {
  const store = useIrisStore();
  const [fillStage, setFillStage] = useState(false);
  const [splashVisible, setSplashVisible] = useState(false);
  const stageRef = useRef<HTMLDivElement | null>(null);
  const [stageSize, setStageSize] = useState({ w: 1440, h: 860 });

  useEffect(() => {
    const updateSize = () => {
      if (!stageRef.current) return;
      setStageSize({
        w: stageRef.current.clientWidth,
        h: stageRef.current.clientHeight,
      });
    };
    updateSize();
    window.addEventListener('resize', updateSize);
    return () => window.removeEventListener('resize', updateSize);
  }, []);

  useEffect(() => {
    if (!splashVisible) return;
    const timer = window.setTimeout(() => setSplashVisible(false), 1450);
    return () => window.clearTimeout(timer);
  }, [splashVisible]);

  const spec = FRAME_SPECS[store.platform];

  const scale = useMemo(() => {
    const padX = fillStage ? 12 : 36;
    const padY = fillStage ? 12 : 32;
    const availW = Math.max(320, stageSize.w - padX);
    const availH = Math.max(320, stageSize.h - padY);
    const ratio = Math.min(availW / spec.w, availH / spec.h);
    return fillStage ? ratio : Math.min(1, ratio);
  }, [fillStage, spec.w, spec.h, stageSize.w, stageSize.h]);

  const rootClasses = useMemo(() => {
    const list = ['iris-stage-root'];
    if (store.theme === 'light') list.push('theme-light');
    if (store.glassMode === 'tinted') list.push('glass-tinted');
    if (store.accent === 'prism') list.push('accent-prism');
    if (store.accent === 'aurora') list.push('accent-aurora');
    if (store.motionSpeed === 'slow') list.push('slow-motion');
    if (store.motionSpeed === 'reduced') list.push('reduced-motion');
    return list.join(' ');
  }, [store.theme, store.glassMode, store.accent, store.motionSpeed]);

  const isPhone = store.platform === 'phone-port' || store.platform === 'phone-land';
  const isTablet = store.platform === 'tablet-land' || store.platform === 'tablet-port';

  return (
    <div
      className={`${rootClasses} flex h-screen w-screen flex-col overflow-hidden select-none`}
      style={{
        background:
          store.theme === 'light'
            ? 'radial-gradient(circle at 20% 0%, #eef0f6 0%, #dfe3ec 100%)'
            : 'radial-gradient(circle at 20% 0%, #151722 0%, #07080d 100%)',
        color: 'var(--fg-1)',
      }}
    >
      <PrototypeStageBar
        store={store}
        fillStage={fillStage}
        onToggleFill={() => setFillStage((v) => !v)}
        onReplaySplash={() => setSplashVisible(true)}
      />

      <main
        ref={stageRef}
        className="relative flex flex-1 items-center justify-center overflow-hidden"
      >
        <div
          style={{
            width: spec.w * scale,
            height: spec.h * scale,
            transition: 'width 0.36s var(--spring), height 0.36s var(--spring)',
          }}
          className="relative shrink-0 overflow-hidden"
        >
          <div
            style={{
              width: spec.w,
              height: spec.h,
              transform: `scale(${scale})`,
              transformOrigin: 'top left',
              borderRadius: spec.radius,
              border: '1px solid var(--glass-rim)',
              boxShadow:
                store.theme === 'light'
                  ? '0 28px 80px rgba(15, 23, 42, 0.18), 0 4px 16px rgba(15, 23, 42, 0.08)'
                  : '0 34px 96px rgba(0, 0, 0, 0.72), 0 4px 20px rgba(0, 0, 0, 0.42)',
              transition:
                'transform 0.36s var(--spring), border-radius 0.36s var(--spring), box-shadow 0.3s ease',
            }}
            className="relative overflow-hidden"
          >
            {store.platform === 'desktop' && <DesktopShell store={store} />}
            {(isPhone || isTablet) && <MobileTabletShell store={store} />}
            {store.platform === 'tv' && <TvShell store={store} />}

            <RepoSiteModal store={store} />
            <PanQrLoginModal store={store} />
            <CommandPaletteModal store={store} />
            <BackupRestoreModal store={store} />
            <AppUpdateModal store={store} />

            <LiquidToast message={store.toastMessage} />

            <AnimatePresence>
              {splashVisible && (
                <motion.div
                  initial={{ opacity: 0 }}
                  animate={{ opacity: 1 }}
                  exit={{ opacity: 0, scale: 1.03 }}
                  transition={{ duration: 0.35, ease: [0.22, 1, 0.36, 1] }}
                  onClick={() => setSplashVisible(false)}
                  className="dark-forced absolute inset-0 z-50 flex flex-col items-center justify-center cursor-pointer"
                  style={{ background: '#05060b' }}
                >
                  <img
                    src={
                      store.platform === 'phone-port'
                        ? '/assets/art/splash_phone.jpg'
                        : '/assets/art/splash_wide.jpg'
                    }
                    alt="Irisoptic 启动画面"
                    className="absolute inset-0 h-full w-full object-cover opacity-55"
                  />
                  <div
                    className="absolute inset-0"
                    style={{
                      background:
                        'radial-gradient(circle at 50% 45%, rgba(10,12,20,0.22) 0%, rgba(5,6,11,0.88) 78%)',
                    }}
                  />
                  <motion.div
                    initial={{ opacity: 0, y: 12, scale: 0.96 }}
                    animate={{ opacity: 1, y: 0, scale: 1 }}
                    transition={{ duration: 0.42, ease: [0.22, 1, 0.36, 1] }}
                    className="relative z-10 flex flex-col items-center gap-4"
                  >
                    <img
                      src="/assets/art/brand_dark.webp"
                      alt="Irisoptic"
                      className="h-14 w-auto object-contain"
                    />
                    <p
                      className="font-medium tracking-tight text-white/75"
                      style={{ fontSize: 'var(--text-body)' }}
                    >
                      多仓聚合与跨端私人影院
                    </p>
                  </motion.div>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        </div>
      </main>

      <ContextMenuPopover
        menu={store.contextMenu}
        onClose={() => store.setContextMenu(null)}
        onPlay={(t) => store.startVodPlayback(t.id)}
        onDetail={(t) => store.openDetail(t.id)}
        onFavorite={(t) => store.toggleFavorite(t.id)}
        onSearchSame={(t) => {
          store.setActiveTab('search');
          store.runMultiSiteSearch(t.title);
        }}
        isFavorite={
          store.contextMenu ? store.favorites.includes(store.contextMenu.title.id) : false
        }
      />
    </div>
  );
}
