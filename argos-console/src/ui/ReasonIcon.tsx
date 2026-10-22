import {
  Bomb,
  Bug,
  Coins,
  Crosshair,
  EyeOff,
  Flag,
  Flame,
  Gavel,
  Ghost,
  IdCard,
  Link,
  Megaphone,
  MessageSquareWarning,
  MessagesSquare,
  OctagonAlert,
  Pickaxe,
  Shirt,
  Skull,
  Sword,
  TriangleAlert,
  Users,
  VenetianMask,
  Wrench,
  Zap,
  type LucideIcon,
} from "lucide-react";

/** The icons a catalogue reason can have, by the name the Core stores. */
export const REASON_ICONS: Record<string, { icon: LucideIcon; label: string }> = {
  gavel: { icon: Gavel, label: "Gavel" },
  crosshair: { icon: Crosshair, label: "Crosshair" },
  wrench: { icon: Wrench, label: "Wrench" },
  bug: { icon: Bug, label: "Bug" },
  pickaxe: { icon: Pickaxe, label: "Pickaxe" },
  bomb: { icon: Bomb, label: "Bomb" },
  users: { icon: Users, label: "Group" },
  "id-card": { icon: IdCard, label: "Name tag" },
  shirt: { icon: Shirt, label: "Skin" },
  "venetian-mask": { icon: VenetianMask, label: "Mask" },
  ghost: { icon: Ghost, label: "Ghost" },
  "eye-off": { icon: EyeOff, label: "Hidden" },
  "message-square-warning": { icon: MessageSquareWarning, label: "Rude message" },
  "messages-square": { icon: MessagesSquare, label: "Messages" },
  flame: { icon: Flame, label: "Flame" },
  megaphone: { icon: Megaphone, label: "Megaphone" },
  link: { icon: Link, label: "Link" },
  "octagon-alert": { icon: OctagonAlert, label: "Stop sign" },
  "triangle-alert": { icon: TriangleAlert, label: "Warning" },
  coins: { icon: Coins, label: "Coins" },
  sword: { icon: Sword, label: "Sword" },
  skull: { icon: Skull, label: "Skull" },
  zap: { icon: Zap, label: "Lightning" },
  flag: { icon: Flag, label: "Flag" },
};

/** A reason's icon; a gavel for reasons without one. */
export function ReasonIcon({ name, className = "size-4" }: { name: string | null | undefined; className?: string }) {
  const Icon = (name ? REASON_ICONS[name]?.icon : undefined) ?? Gavel;
  return <Icon aria-hidden className={className} />;
}
