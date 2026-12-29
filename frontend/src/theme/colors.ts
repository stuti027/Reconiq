import { Chart, Tooltip, defaults } from "chart.js";

/** Chart colours. The rest of the palette is the set of CSS variables at the top of index.css. */
export const chartColors = {
  series: "#0e5f66",
  seriesFill: "rgba(29, 130, 150, 0.14)",
  completed: "#008573",
  failed: "#b3261e",
  pending: "#c08400",
  unknown: "#71868a",
};

// The tooltip has no defaults to change until it is registered.
Chart.register(Tooltip);

defaults.font.family = '"Manrope", sans-serif';
defaults.color = "#4f696d";
defaults.borderColor = "#e3ecea";
defaults.plugins.tooltip.backgroundColor = "#082b30";
defaults.plugins.tooltip.cornerRadius = 2;
defaults.plugins.tooltip.padding = 10;
