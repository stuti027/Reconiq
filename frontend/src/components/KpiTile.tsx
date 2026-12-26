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
  // Words such as "Not available yet" are set smaller than numbers.
  const isText = !/\d/.test(String(value));

  return (
    <div className="kpi-tile">
      <p className="kpi-title">{title}</p>
      <h2 className={isText ? "kpi-value kpi-value-text" : "kpi-value"}>{value}</h2>
      {subtitle && <p className="kpi-subtitle">{subtitle}</p>}
    </div>
  );
}
