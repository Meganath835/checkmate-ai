"use client";

import { CheckCircle2, Plus, X } from "lucide-react";
import { useEffect, useState } from "react";
import { PageHeader } from "@/components/shared/page";
import { ErrorState, InlineError, LoadingCards } from "@/components/shared/states";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input, Label, Select, Switch } from "@/components/ui/form";
import { useCoachStatus, useEngineStatus, useProfile, useSettings, useUpdateProfile, useUpdateSettings } from "@/lib/queries";
import { coachKeyName } from "@/lib/format";
import type { Settings } from "@/lib/types";

export default function SettingsPage() {
  const profile = useProfile();
  const settings = useSettings();
  const engine = useEngineStatus();
  const coach = useCoachStatus();

  if (profile.isLoading || settings.isLoading) return <><PageHeader title="Settings" /><LoadingCards count={2} /></>;
  if (profile.error || settings.error || !profile.data || !settings.data)
    return <><PageHeader title="Settings" /><ErrorState error={profile.error ?? settings.error} /></>;

  return (
    <>
      <PageHeader title="Settings" description="Your local player profile and coaching preferences. No account is needed for this version." />
      <div className="grid gap-6 lg:grid-cols-2">
        <ProfileForm initial={profile.data} />
        <PreferencesForm initial={settings.data} />
        <Card className="lg:col-span-2">
          <CardHeader><div><CardTitle>System status</CardTitle><CardDescription>Server-side services used by Checkmate AI.</CardDescription></div></CardHeader>
          <CardContent className="grid gap-3 text-sm sm:grid-cols-2">
            <div className="rounded-lg bg-bg p-3">
              <p className="text-xs text-subtle">Chess engine</p>
              <p className={engine.data?.available ? "text-success" : "text-warning"}>{engine.data?.available ? engine.data.name : "Unavailable"}</p>
              {!engine.data?.available && <p className="text-xs text-muted">{engine.data?.message}</p>}
            </div>
            <div className="rounded-lg bg-bg p-3">
              <p className="text-xs text-subtle">AI coach</p>
              <p className={coach.data?.configured ? "text-success" : "text-warning"}>{coach.data?.configured ? `Configured (${coach.data.model})` : "Not configured"}</p>
              {!coach.data?.configured && <p className="text-xs text-muted">Set {coachKeyName(coach.data?.provider)} on the backend.</p>}
            </div>
          </CardContent>
        </Card>
      </div>
    </>
  );
}

function ProfileForm({ initial }: { initial: { displayName: string; rating: number | null; ratingType: string | null; usernames: string[] } }) {
  const update = useUpdateProfile();
  const [name, setName] = useState(initial.displayName);
  const [rating, setRating] = useState(initial.rating?.toString() ?? "");
  const [ratingType, setRatingType] = useState(initial.ratingType ?? "");
  const [usernames, setUsernames] = useState(initial.usernames);
  const [newName, setNewName] = useState("");

  function addName() {
    const v = newName.trim();
    if (v && !usernames.some((u) => u.toLowerCase() === v.toLowerCase()) && usernames.length < 10) setUsernames([...usernames, v]);
    setNewName("");
  }

  return (
    <Card>
      <CardHeader><div><CardTitle>Player profile</CardTitle><CardDescription>Your chess usernames identify your side in imported games.</CardDescription></div></CardHeader>
      <CardContent className="space-y-4">
        <div><Label htmlFor="dn">Display name</Label><Input id="dn" value={name} maxLength={80} onChange={(e) => setName(e.target.value)} /></div>
        <div className="grid grid-cols-2 gap-3">
          <div><Label htmlFor="rt">Rating</Label><Input id="rt" type="number" min={100} max={3500} value={rating} onChange={(e) => setRating(e.target.value)} placeholder="e.g. 1450" /></div>
          <div>
            <Label htmlFor="rtt">Rating type</Label>
            <Select id="rtt" value={ratingType} onChange={(e) => setRatingType(e.target.value)}>
              <option value="">Not set</option>
              {["BULLET", "BLITZ", "RAPID", "CLASSICAL", "FIDE", "OTHER"].map((t) => <option key={t} value={t}>{t.charAt(0) + t.slice(1).toLowerCase()}</option>)}
            </Select>
          </div>
        </div>
        <div>
          <Label htmlFor="un">Chess usernames</Label>
          <div className="mb-2 flex flex-wrap gap-1.5">
            {usernames.length === 0 && <span className="text-xs text-subtle">None yet</span>}
            {usernames.map((u) => (
              <Badge key={u} className="text-fg">{u}<button aria-label={`Remove ${u}`} onClick={() => setUsernames(usernames.filter((x) => x !== u))}><X className="size-3" /></button></Badge>
            ))}
          </div>
          <div className="flex gap-2">
            <Input id="un" value={newName} maxLength={80} onChange={(e) => setNewName(e.target.value)} onKeyDown={(e) => e.key === "Enter" && (e.preventDefault(), addName())} placeholder="Add a username" />
            <Button variant="secondary" size="icon" aria-label="Add username" onClick={addName}><Plus /></Button>
          </div>
        </div>
        <InlineError error={update.error} />
        <div className="flex items-center gap-3">
          <Button
            disabled={!name.trim() || update.isPending}
            onClick={() => update.mutate({ displayName: name.trim(), rating: rating ? Number(rating) : null, ratingType: ratingType || null, usernames })}
          >
            Save profile
          </Button>
          {update.isSuccess && <span className="flex items-center gap-1 text-xs text-success"><CheckCircle2 className="size-3.5" /> Saved</span>}
        </div>
      </CardContent>
    </Card>
  );
}

function PreferencesForm({ initial }: { initial: Settings }) {
  const update = useUpdateSettings();
  const [s, setS] = useState(initial);
  useEffect(() => setS(initial), [initial]);
  const set = <K extends keyof Settings>(k: K, v: Settings[K]) => setS((prev) => ({ ...prev, [k]: v }));

  return (
    <Card>
      <CardHeader><div><CardTitle>Coaching &amp; analysis preferences</CardTitle><CardDescription>How the coach explains, and how deep Stockfish searches.</CardDescription></div></CardHeader>
      <CardContent className="space-y-4">
        <div className="grid grid-cols-2 gap-3">
          <div>
            <Label htmlFor="lvl">Explanation level</Label>
            <Select id="lvl" value={s.explanationLevel} onChange={(e) => set("explanationLevel", e.target.value as Settings["explanationLevel"])}>
              <option value="BEGINNER">Beginner</option><option value="INTERMEDIATE">Intermediate</option><option value="ADVANCED">Advanced</option>
            </Select>
          </div>
          <div>
            <Label htmlFor="vb">Answer length</Label>
            <Select id="vb" value={s.coachVerbosity} onChange={(e) => set("coachVerbosity", e.target.value as Settings["coachVerbosity"])}>
              <option value="CONCISE">Concise</option><option value="BALANCED">Balanced</option><option value="DETAILED">Detailed</option>
            </Select>
          </div>
        </div>
        <div>
          <Label htmlFor="depth">Stockfish depth: <span className="font-mono text-fg">{s.analysisDepth}</span></Label>
          <input id="depth" type="range" min={10} max={22} value={s.analysisDepth} onChange={(e) => set("analysisDepth", Number(e.target.value))} className="w-full accent-[var(--color-accent)]" />
          <p className="text-xs text-subtle">Deeper is more accurate but slower (≈20–40 s per game at 16). Applies to new analyses.</p>
        </div>
        <label className="flex items-center justify-between gap-3 text-sm">Analyse games automatically after import <Switch checked={s.autoAnalyze} onCheckedChange={(v) => set("autoAnalyze", v)} /></label>
        <label className="flex items-center justify-between gap-3 text-sm">Show board coordinates <Switch checked={s.showCoordinates} onCheckedChange={(v) => set("showCoordinates", v)} /></label>
        <InlineError error={update.error} />
        <div className="flex items-center gap-3">
          <Button disabled={update.isPending} onClick={() => update.mutate(s)}>Save preferences</Button>
          {update.isSuccess && <span className="flex items-center gap-1 text-xs text-success"><CheckCircle2 className="size-3.5" /> Saved</span>}
        </div>
      </CardContent>
    </Card>
  );
}
