import { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Check, ChevronDown, RotateCcw } from 'lucide-react';
import type { CatalogFilterOptions, CatalogFilterState } from '../../lib/tvboxLogic';
import type { PlatformId } from '../StageBar';

interface LibraryFilterBarProps {
  platform: PlatformId;
  categories: string[];
  options: CatalogFilterOptions;
  filters: CatalogFilterState;
  totalCount: number;
  layoutPrefix: string;
  onChange: (next: CatalogFilterState) => void;
}

type OpenMenuKey = 'region' | 'year' | 'hdr' | 'sort' | null;

const SORT_OPTIONS: Array<{ id: CatalogFilterState['sortBy']; label: string }> = [
  { id: 'default', label: '默认排序' },
  { id: 'score', label: '评分最高' },
  { id: 'year', label: '最新上线' },
];

export function LibraryFilterBar({
  platform,
  categories,
  options,
  filters,
  totalCount,
  layoutPrefix,
  onChange,
}: LibraryFilterBarProps) {
  const isPhone = platform === 'phone';
  const isTV = platform === 'tv';
  const [openMenu, setOpenMenu] = useState<OpenMenuKey>(null);
  const barRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const onDocClick = (e: MouseEvent) => {
      if (barRef.current && !barRef.current.contains(e.target as Node)) {
        setOpenMenu(null);
      }
    };
    document.addEventListener('mousedown', onDocClick);
    return () => document.removeEventListener('mousedown', onDocClick);
  }, []);

  const hasSecondaryFilter =
    filters.region !== '全部' ||
    filters.year !== '全部' ||
    filters.hdr !== '全部' ||
    filters.sortBy !== 'default';

  const updateCategory = (category: string) => {
    setOpenMenu(null);
    onChange({
      ...filters,
      category,
      region: '全部',
      year: '全部',
      hdr: '全部',
    });
  };

  const resetSecondary = () => {
    setOpenMenu(null);
    onChange({
      ...filters,
      region: '全部',
      year: '全部',
      hdr: '全部',
      sortBy: 'default',
    });
  };

  const activeSortLabel =
    SORT_OPTIONS.find((s) => s.id === filters.sortBy)?.label ?? '默认排序';

  const dropdowns: Array<{
    key: Exclude<OpenMenuKey, null>;
    title: string;
    activeValue: string;
    isFiltered: boolean;
    items: Array<{ value: string; label: string }>;
    onSelect: (val: string) => void;
  }> = [
    {
      key: 'region',
      title: '地区',
      activeValue: filters.region,
      isFiltered: filters.region !== '全部',
      items: options.regions.map((r) => ({ value: r, label: r })),
      onSelect: (region) => onChange({ ...filters, region }),
    },
    {
      key: 'year',
      title: '年份',
      activeValue: filters.year,
      isFiltered: filters.year !== '全部',
      items: options.years.map((y) => ({ value: y, label: y })),
      onSelect: (year) => onChange({ ...filters, year }),
    },
    ...(!isPhone
      ? [
          {
            key: 'hdr' as const,
            title: '规格',
            activeValue: filters.hdr,
            isFiltered: filters.hdr !== '全部',
            items: options.hdrs.map((h) => ({ value: h, label: h })),
            onSelect: (hdr: string) => onChange({ ...filters, hdr }),
          },
        ]
      : []),
    {
      key: 'sort',
      title: '排序',
      activeValue: activeSortLabel,
      isFiltered: filters.sortBy !== 'default',
      items: SORT_OPTIONS.map((s) => ({ value: s.id, label: s.label })),
      onSelect: (val) =>
        onChange({ ...filters, sortBy: val as CatalogFilterState['sortBy'] }),
    },
  ];

  const renderDropdown = (d: (typeof dropdowns)[number], alignRight = false) => {
    const isOpen = openMenu === d.key;
    const buttonLabel = d.isFiltered
      ? d.key === 'sort' || isPhone
        ? d.activeValue
        : `${d.title} · ${d.activeValue}`
      : d.title;

    return (
      <div key={d.key} className="relative shrink-0">
        <button
          type="button"
          onClick={() => setOpenMenu(isOpen ? null : d.key)}
          aria-expanded={isOpen}
          aria-haspopup="listbox"
          className={`flex shrink-0 items-center gap-1.5 rounded-full font-medium tabular-nums whitespace-nowrap transition-colors duration-150 ${
            isTV
              ? 'h-10 px-4 text-[14px]'
              : isPhone
                ? 'h-8 px-3 text-[12px]'
                : 'h-8.5 px-3.5 text-[12.5px]'
          } ${
            d.isFiltered || isOpen
              ? 'btn-primary-ui'
              : 'btn-ui-subtle'
          }`}
        >
          <span className={isPhone ? 'max-w-[74px] truncate whitespace-nowrap' : 'whitespace-nowrap'}>
            {buttonLabel}
          </span>
          <ChevronDown
            className={`h-3.5 w-3.5 shrink-0 opacity-70 transition-transform duration-150 ${
              isOpen ? 'rotate-180' : ''
            }`}
          />
        </button>

        <AnimatePresence>
          {isOpen && (
            <motion.div
              initial={{ opacity: 0, y: 4 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: 3 }}
              transition={{ duration: 0.14, ease: [0.16, 1, 0.3, 1] }}
              role="listbox"
              aria-label={`选择${d.title}`}
              className={`surface-sheet absolute top-full z-40 mt-2 min-w-[148px] overflow-hidden rounded-[14px] p-1.5 text-[var(--ink-1)] ${
                alignRight ? 'right-0' : 'left-0'
              }`}
            >
              {d.items.map((opt) => {
                const selected =
                  d.key === 'sort'
                    ? opt.value === filters.sortBy
                    : opt.value === d.activeValue;
                return (
                  <button
                    key={opt.value}
                    type="button"
                    role="option"
                    aria-selected={selected}
                    onClick={() => {
                      d.onSelect(opt.value);
                      setOpenMenu(null);
                    }}
                    className={`flex w-full items-center justify-between gap-3 rounded-[9px] px-2.5 py-1.5 text-left text-[12.5px] font-medium tabular-nums transition-colors duration-120 ${
                      selected
                        ? 'bg-[var(--accent-soft)] font-semibold text-[var(--accent)]'
                        : 'text-[var(--ink-1)] hover:bg-[var(--soft-fill)]'
                    }`}
                  >
                    <span className="whitespace-nowrap">{opt.label}</span>
                    {selected && <Check className="h-3.5 w-3.5 shrink-0" />}
                  </button>
                );
              })}
            </motion.div>
          )}
        </AnimatePresence>
      </div>
    );
  };

  if (isPhone) {
    return (
      <div ref={barRef} className="mt-3 space-y-3">
        {/* Clean Architectural Underline Category Bar */}
        <div className="no-scrollbar flex items-center gap-5 overflow-x-auto border-b border-[var(--hairline)]">
          {categories.map((cat) => {
            const active = filters.category === cat;
            return (
              <button
                key={cat}
                type="button"
                onClick={() => updateCategory(cat)}
                className={`relative shrink-0 pb-2.5 text-[13.5px] font-medium whitespace-nowrap transition-colors duration-150 ${
                  active ? 'font-semibold text-[var(--ink-1)]' : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
                }`}
              >
                <span>{cat}</span>
                {active && (
                  <motion.span
                    layoutId={`${layoutPrefix}-cat-rule`}
                    transition={{ type: 'spring', stiffness: 480, damping: 38 }}
                    className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                  />
                )}
              </button>
            );
          })}
        </div>

        {/* Crisp Optical Filter Triggers */}
        <div className="flex items-center justify-between gap-2">
          <div className="flex min-w-0 flex-wrap items-center gap-1.5">
            {dropdowns.map((d, idx) => renderDropdown(d, idx === dropdowns.length - 1))}
            {hasSecondaryFilter && (
              <button
                type="button"
                onClick={resetSecondary}
                aria-label="重置筛选"
                className="btn-ui-subtle flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-[var(--ink-2)]"
              >
                <RotateCcw className="h-3.5 w-3.5" />
              </button>
            )}
          </div>
          <span className="font-tech shrink-0 whitespace-nowrap text-[11.5px] text-[var(--ink-3)]">
            {String(totalCount).padStart(2, '0')} 部
          </span>
        </div>
      </div>
    );
  }

  return (
    <div
      ref={barRef}
      className="flex flex-wrap items-end justify-between gap-4 border-b border-[var(--hairline)]"
    >
      {/* Left: Typographic Underline Category Index */}
      <div className="flex items-center gap-7">
        {categories.map((cat) => {
          const active = filters.category === cat;
          return (
            <button
              key={cat}
              type="button"
              onClick={() => updateCategory(cat)}
              className={`relative shrink-0 pb-3.5 font-medium whitespace-nowrap transition-colors duration-150 ${
                isTV ? 'text-[16px]' : 'text-[14px]'
              } ${
                active
                  ? 'font-semibold text-[var(--ink-1)]'
                  : 'text-[var(--ink-3)] hover:text-[var(--ink-1)]'
              }`}
            >
              <span>{cat}</span>
              {active && (
                <motion.span
                  layoutId={`${layoutPrefix}-cat-rule`}
                  transition={{ type: 'spring', stiffness: 480, damping: 38 }}
                  className="prism-underline absolute right-0 bottom-0 left-0 h-[2.5px]"
                />
              )}
            </button>
          );
        })}
      </div>

      {/* Right: Crisp Optical Dropdown Triggers + Monospace Counter */}
      <div className="flex shrink-0 items-center gap-2 pb-2.5">
        {dropdowns.map((d, idx) => renderDropdown(d, idx >= dropdowns.length - 2))}
        {hasSecondaryFilter && (
          <button
            type="button"
            onClick={resetSecondary}
            aria-label="重置筛选条件"
            title="重置筛选条件"
            className={`btn-ui-subtle flex shrink-0 items-center justify-center rounded-full text-[var(--ink-2)] ${
              isTV ? 'h-10 w-10' : 'h-8.5 w-8.5'
            }`}
          >
            <RotateCcw className="h-3.5 w-3.5" />
          </button>
        )}
        <span
          className={`font-tech ml-1 shrink-0 whitespace-nowrap border-l border-[var(--hairline)] pl-3 text-[var(--ink-3)] ${
            isTV ? 'text-[13px]' : 'text-[12px]'
          }`}
        >
          {String(totalCount).padStart(2, '0')} 部
        </span>
      </div>
    </div>
  );
}
