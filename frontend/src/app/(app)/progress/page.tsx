import { redirect } from "next/navigation";

/** Progress now lives on the Insights page (trends are shown next to each weakness). */
export default function ProgressPage() {
  redirect("/insights#trends");
}
