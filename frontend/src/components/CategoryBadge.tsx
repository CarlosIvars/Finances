import { createElement } from 'react';
import { getCategoryIconComponent } from '../lib/categoryIcons';
import type { Category } from '../services/api';

interface CategoryBadgeProps {
    categoryName?: string | null;
    parentCategoryName?: string | null;
    categoryColor?: string | null;
    categoryIcon?: string | null;
    categories?: Category[];
    categoryId?: number | null;
    size?: 'xs' | 'sm' | 'md' | 'lg';
    variant?: 'pill' | 'icon-only' | 'row';
    className?: string;
    onClick?: (e: React.MouseEvent) => void;
}

export const CategoryBadge: React.FC<CategoryBadgeProps> = ({
    categoryName,
    parentCategoryName,
    categoryColor,
    categoryIcon,
    categories,
    categoryId,
    size = 'sm',
    variant = 'pill',
    className = '',
    onClick
}) => {
    // Look up category in categories list if available
    let resolvedName = categoryName;
    let resolvedParent = parentCategoryName;
    let resolvedColor = categoryColor;
    let resolvedIcon = categoryIcon;

    if (categories && (categoryId || categoryName)) {
        const found = categories.find(c => 
            (categoryId && c.id === categoryId) || 
            (categoryName && c.name.toLowerCase() === categoryName.toLowerCase())
        );
        if (found) {
            resolvedName = resolvedName || found.name;
            resolvedParent = resolvedParent || found.parent_name;
            resolvedColor = resolvedColor || found.color;
            resolvedIcon = resolvedIcon || found.icon;
        }
    }

    const defaultColor = '#64748b';
    const finalColor = resolvedColor || defaultColor;
    const icon = (className: string) => createElement(getCategoryIconComponent(resolvedIcon, resolvedName), { className });

    const displayName = resolvedParent 
        ? `${resolvedParent} › ${resolvedName || 'General'}`
        : (resolvedName || 'Sin categoría');

    // Sizing maps
    const sizeConfig = {
        xs: {
            box: 'w-5 h-5 rounded-md',
            icon: 'w-3 h-3',
            text: 'text-[10px] px-1.5 py-0.5',
            gap: 'gap-1',
        },
        sm: {
            box: 'w-6 h-6 rounded-lg',
            icon: 'w-3.5 h-3.5',
            text: 'text-xs px-2.5 py-1',
            gap: 'gap-1.5',
        },
        md: {
            box: 'w-8 h-8 rounded-xl',
            icon: 'w-4 h-4',
            text: 'text-sm px-3 py-1.5',
            gap: 'gap-2',
        },
        lg: {
            box: 'w-10 h-10 rounded-xl',
            icon: 'w-5 h-5',
            text: 'text-base px-3.5 py-2',
            gap: 'gap-2.5',
        }
    }[size];

    if (variant === 'icon-only') {
        return (
            <div 
                className={`${sizeConfig.box} flex items-center justify-center flex-shrink-0 transition-transform ${className}`}
                style={{
                    backgroundColor: `${finalColor}22`,
                    color: finalColor,
                    border: `1.5px solid ${finalColor}50`
                }}
                title={displayName}
                onClick={onClick}
            >
                {icon(sizeConfig.icon)}
            </div>
        );
    }

    if (variant === 'row') {
        return (
            <div 
                className={`flex items-center ${sizeConfig.gap} ${className}`}
                onClick={onClick}
            >
                <div 
                    className={`${sizeConfig.box} flex items-center justify-center flex-shrink-0 shadow-sm`}
                    style={{
                        backgroundColor: `${finalColor}22`,
                        color: finalColor,
                        border: `1.5px solid ${finalColor}50`
                    }}
                >
                    {icon(sizeConfig.icon)}
                </div>
                <div className="flex flex-col min-w-0">
                    <span className="text-sm font-semibold text-foreground truncate">
                        {resolvedName || 'Sin categoría'}
                    </span>
                    {resolvedParent && (
                        <span className="text-[11px] text-muted-foreground truncate font-medium">
                            {resolvedParent}
                        </span>
                    )}
                </div>
            </div>
        );
    }

    // Default: 'pill'
    return (
        <span
            className={`inline-flex items-center ${sizeConfig.gap} ${sizeConfig.text} rounded-full font-semibold shadow-sm transition-all border ${
                onClick ? 'cursor-pointer hover:ring-2 hover:ring-primary/20' : ''
            } ${className}`}
            style={{
                backgroundColor: `${finalColor}15`,
                borderColor: `${finalColor}40`,
            }}
            onClick={onClick}
            title={displayName}
        >
            <span 
                className="w-4 h-4 rounded-full flex items-center justify-center flex-shrink-0"
                style={{
                    backgroundColor: `${finalColor}25`,
                    color: finalColor,
                }}
            >
                {icon('w-2.5 h-2.5')}
            </span>
            <span className="truncate max-w-[200px]" style={{ color: finalColor }}>
                {displayName}
            </span>
        </span>
    );
};

