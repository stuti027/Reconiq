interface KpiTileProps {
  title: string;
  value: string | number;
  subtitle?: string;
}

export function KpiTile({
  title,
  value,
  subtitle,
}: KpiTileProps) {
  return (
    <div className="kpi-tile">
      <p className="kpi-title">{title}</p>
      <h2 className="kpi-value">{value}</h2>
      {subtitle && <p className="kpi-subtitle">{subtitle}</p>}
    </div>
  );
}
