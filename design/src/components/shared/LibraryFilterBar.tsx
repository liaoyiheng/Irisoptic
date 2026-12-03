import { useEffect, useRef, useState } from 'react';
import { Check, ChevronDown, RotateCcw } from 'lucide-react';

export interface FilterOptionItem {
  value: string;
  label: string;
}

export interface FilterGroupDef {
  key: string;
  name: string;
  defaultValue: string;
  options: FilterOptionItem[];
}

export interface CategoryTabDef {
  id: string;
  name: string;
}

interface LibraryFilterBarProps {
  categories: CategoryTabDef[];
  selectedCategory: string;
  onSelectCategory: (id: string) => void;
  filterGroups: FilterGroupDef[];
  selectedFilters: Record<string, string>;
  onSelectFilter: (groupKey: string, value: string) => void;
  onResetFilters: () => void;
  totalCount: number;
  compact?: boolean;
  showBottomLine?: boolean;
}

/**
 * 1:1 implementation of Desktop `LibraryFilterBar.qml` and Mobile `MobileCatalogFilterBar.kt`:
 * - Left: Connected segmented category capsule with solid primary active pill (#11131A light / #F5F7FC dark)
 * - Right: Compact dropdown triggers (`类型 ∨`, `地区 ∨`, `年代 ∨`, `排序 ∨`) with frosted popovers,
 *          active blue dot, circular reset button, and tabular `共 N 部` count.
 */
export function LibraryFilterBar({
  categories,
  selectedCategory,
  onSelectCategory,
  filterGroups,
  selectedFilters,
  onSelectFilter,
  onResetFilters,
  totalCount,
  compact = false,
  showBottomLine = true,
}: LibraryFilterBarProps) {
  const [openKey, setOpenKey] = useState<string | null>(null);
  const rootRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!openKey) return;
    const handlePointerDown = (ev: MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(ev.target as Node)) {
        setOpenKey(null);
      }
    };
    const handleKey = (ev: KeyboardEvent) => {
      if (ev.key === 'Escape') setOpenKey(null);
    };
    document.addEventListener('mousedown', handlePointerDown);
    document.addEventListener('keydown', handleKey);
    return () => {
      document.removeEventListener('mousedown', handlePointerDown);
      document.removeEventListener('keydown', handleKey);
    };
  }, [openKey]);

  const hasActiveFilter = filterGroups.some((g) => {
    const cur = selectedFilters[g.key] ?? g.defaultValue;
    return cur !== g.defaultValue;
  });

  return (
    <div
      ref={rootRef}
      className={`relative z-20 ${showBottomLine ? 'border-b border-[var(--hairline)] pb-3.5' : ''}`}
    >
      <div
        className={`flex ${
          compact ? 'flex-col gap-2.5' : 'flex-wrap items-center justify-between gap-3'
        }`}
      >
        {/* Left: Connected Category Capsule */}
        <div
          className={`no-scrollbar inline-flex max-w-full items-center gap-0.5 overflow-x-auto rounded-full border border-[var(--hairline)] bg-[var(--surface-elevated)] p-0.5 shadow-[0_2px_10px_-4px_rgba(17,24,39,0.08)] dark:bg-[var(--surface-subtle)] ${
            compact ? 'self-start' : ''
          }`}
        >
          {categories.map((cat) => {
            const active = cat.id === selectedCategory;
            return (
              <button
                key={cat.id}
                type="button"
                onClick={() => onSelectCategory(cat.id)}
                className={`shrink-0 rounded-full transition-colors ${
                  compact ? 'h-[30px] px-3.5 text-[12px]' : 'h-[32px] px-4 text-[13px]'
                } font-medium ${
                  active
                    ? 'bg-[var(--thumb-bg)] font-semibold text-[var(--thumb-ink)] shadow-xs'
                    : 'text-[var(--ink-2)] hover:bg-[var(--soft-fill)] hover:text-[var(--ink-1)]'
                }`}
              >
                {cat.name}
              </button>
            );
          })}
        </div>

        {/* Right: Compact Filter Dropdown Triggers + Reset + Tabular Count */}
        <div
          className={`flex items-center gap-1.5 ${
            compact ? 'w-full justify-between' : 'flex-wrap justify-end'
          }`}
        >
          <div className="flex flex-wrap items-center gap-1.5">
            {filterGroups.map((group, idx) => {
              const curVal = selectedFilters[group.key] ?? group.defaultValue;
              const isFiltered = curVal !== group.defaultValue;
              const isOpen = openKey === group.key;
              const curOpt = group.options.find((o) => o.value === curVal);
              const label = isFiltered
                ? group.key === 'sort'
                  ? curOpt?.label ?? group.name
                  : `${group.name} · ${curOpt?.label ?? curVal}`
                : group.name;
              const alignRight = !compact && idx >= filterGroups.length - 2;

              return (
                <div key={group.key} className="relative">
                  <button
                    type="button"
                    onClick={() => setOpenKey((prev) => (prev === group.key ? null : group.key))}
                    className={`inline-flex h-[30px] items-center gap-1.5 rounded-[8px] px-2.5 text-[12px] font-medium transition-colors ${
                      isFiltered || isOpen
                        ? 'border border-[var(--accent)]/40 bg-[var(--accent-soft)] text-[var(--accent)]'
                        : 'border border-transparent bg-[var(--soft-fill)] text-[var(--ink-2)] hover:bg-[var(--soft-fill-hover)] hover:text-[var(--ink-1)]'
                    }`}
                  >
                    {isFiltered && (
                      <span className="h-[5px] w-[5px] rounded-full bg-[var(--accent)]" />
                    )}
                    <span className="font-tech">{label}</span>
                    <ChevronDown
                      className={`h-3.5 w-3.5 opacity-70 transition-transform duration-150 ${
                        isOpen ? 'rotate-180' : ''
                      }`}
                    />
                  </button>

                  {isOpen && (
                    <div
                      role="listbox"
                      aria-label={group.name}
                      className={`surface-glass-strong absolute top-[36px] z-50 max-h-[268px] min-w-[152px] overflow-y-auto rounded-[14px] p-1.5 shadow-xl ${
                        alignRight ? 'right-0' : 'left-0'
                      }`}
                    >
                      {group.options.map((opt) => {
                        const selected = opt.value === curVal;
                        return (
                          <button
                            key={opt.value || '__all__'}
                            type="button"
                            role="option"
                            aria-selected={selected}
                            onClick={() => {
                              onSelectFilter(group.key, opt.value);
                              setOpenKey(null);
                            }}
                            className={`flex h-[34px] w-full items-center justify-between gap-2 rounded-[9px] px-2.5 text-left text-[13px] transition-colors ${
                              selected
                                ? 'bg-[var(--accent-soft)] font-semibold text-[var(--accent)]'
                                : 'font-medium text-[var(--ink-1)] hover:bg-[var(--soft-fill)]'
                            }`}
                          >
                            <span className="truncate">{opt.label}</span>
                            {selected && <Check className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />}
                          </button>
                        );
                      })}
                    </div>
                  )}
                </div>
              );
            })}

            {hasActiveFilter && (
              <button
                type="button"
                onClick={() => {
                  setOpenKey(null);
                  onResetFilters();
                }}
                aria-label="重置筛选条件"
                title="重置筛选条件"
                className="flex h-[30px] w-[30px] items-center justify-center rounded-[8px] bg-[var(--soft-fill)] text-[var(--ink-2)] transition-colors hover:bg-[var(--soft-fill-hover)] hover:text-[var(--ink-1)]"
              >
                <RotateCcw className="h-3.5 w-3.5" />
              </button>
            )}
          </div>

          <span className="font-tech pl-1 text-[12px] text-[var(--ink-3)]">
            {compact ? `${totalCount} 部` : `共 ${totalCount} 部`}
          </span>
        </div>
      </div>
    </div>
  );
}
