interface PageHeaderProps {
    title: string;
    description?: React.ReactNode;
    children?: React.ReactNode;
}

export function PageHeader({ title, description, children }: PageHeaderProps) {
    return (
        <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 mb-6">
            <div className="min-w-0">
                <h1 className="text-2xl sm:text-3xl font-bold text-foreground tracking-tight">{title}</h1>
                {description && <p className="text-muted-foreground text-sm mt-1">{description}</p>}
            </div>
            {children && <div className="flex flex-wrap items-center gap-2">{children}</div>}
        </div>
    );
}
