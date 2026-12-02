import { ART_URL } from '../../data/catalog';

interface OpticalBrandBackdropProps {
  visible?: boolean;
  variant?: 'hero' | 'workspace';
  forceDark?: boolean;
  className?: string;
}

/**
 * Restores Irisoptic's signature crystal glass prism rings (brand_light / brand_dark)
 * floating delicately at the upper-right horizon with soft radial feathering so it
 * reinforces unmistakable brand identity without ever competing with foreground UI.
 */
export function OpticalBrandBackdrop({
  visible = true,
  variant = 'workspace',
  forceDark = false,
  className = '',
}: OpticalBrandBackdropProps) {
  if (!visible) return null;

  const isHero = variant === 'hero';

  return (
    <div
      aria-hidden="true"
      className={`pointer-events-none absolute inset-0 z-[12] overflow-hidden select-none ${className}`}
    >
      {/* Light-mode crystal prism glass ring */}
      {!forceDark && (
        <img
          src={ART_URL.brand_light}
          alt=""
          referrerPolicy="no-referrer"
          className={`absolute top-2 -right-8 object-contain transition-opacity duration-500 dark:hidden ${
            isHero
              ? 'h-[320px] w-[460px] opacity-34 mix-blend-multiply'
              : 'h-[320px] w-[460px] opacity-28 mix-blend-multiply'
          }`}
          style={{
            maskImage:
              'radial-gradient(ellipse 62% 62% at 62% 46%, rgba(0,0,0,0.92) 0%, rgba(0,0,0,0.38) 46%, transparent 74%)',
            WebkitMaskImage:
              'radial-gradient(ellipse 62% 62% at 62% 46%, rgba(0,0,0,0.92) 0%, rgba(0,0,0,0.38) 46%, transparent 74%)',
          }}
        />
      )}

      {/* Dark-mode luminous crystal prism glass ring */}
      <img
        src={ART_URL.brand_dark}
        alt=""
        referrerPolicy="no-referrer"
        className={`absolute top-2 -right-8 object-contain transition-opacity duration-500 ${
          forceDark ? 'block' : 'hidden dark:block'
        } ${
          isHero
            ? 'h-[340px] w-[480px] opacity-38 mix-blend-screen'
            : 'h-[320px] w-[460px] opacity-28 mix-blend-screen'
        }`}
        style={{
          maskImage:
            'radial-gradient(ellipse 62% 62% at 62% 46%, rgba(0,0,0,0.92) 0%, rgba(0,0,0,0.36) 46%, transparent 74%)',
          WebkitMaskImage:
            'radial-gradient(ellipse 62% 62% at 62% 46%, rgba(0,0,0,0.92) 0%, rgba(0,0,0,0.36) 46%, transparent 74%)',
        }}
      />
    </div>
  );
}
