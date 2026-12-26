import {
  Ban, Bomb, Bug, Cable, Clock, Coins, Crosshair, EyeOff, Flame, Footprints, Gavel, Ghost, Flag, Hand, IdCard, Link, Megaphone,
  MessageSquareWarning, MessagesSquare, MicOff, OctagonAlert, Pickaxe, Shield, Shirt, Skull, Sword, Swords, TriangleAlert, User, Users,
  VenetianMask, Wrench, Zap, type LucideIcon,
} from "lucide-react";

/** Icons a reason can have, under the names the Core stores and sends to the game. */
export const REASON_ICONS: Record<string, LucideIcon> = {
  crosshair: Crosshair, sword: Sword, swords: Swords, flag: Flag, shirt: Shirt, wrench: Wrench, bug: Bug, zap: Zap, ghost: Ghost, pickaxe: Pickaxe, bomb: Bomb,
  footprints: Footprints, cable: Cable, coins: Coins, clock: Clock, users: Users, user: User, "id-card": IdCard,
  "venetian-mask": VenetianMask, "message-square-warning": MessageSquareWarning, "messages-square": MessagesSquare,
  "mic-off": MicOff, megaphone: Megaphone, link: Link, flame: Flame, skull: Skull, hand: Hand, "eye-off": EyeOff,
  shield: Shield, ban: Ban, "triangle-alert": TriangleAlert, "octagon-alert": OctagonAlert, gavel: Gavel,
};

export function ReasonIcon({ icon, size = 16 }: { icon: string | null; size?: number }) {
  const Icon = (icon ? REASON_ICONS[icon] : undefined) ?? Gavel;
  return <Icon size={size} className="muted" aria-hidden />;
}
