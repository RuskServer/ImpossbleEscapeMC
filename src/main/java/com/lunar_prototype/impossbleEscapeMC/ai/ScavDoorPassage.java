package com.lunar_prototype.impossbleEscapeMC.ai;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Gate;
import org.bukkit.entity.Mob;

/** 経路の扉だけを開け、斜めから来た時は開いた板と枠の間へ正対できる位置を経由する。 */
final class ScavDoorPassage {
    private Location entry, exit;
    private boolean crossing, retried;
    private int deadline, lastProgress, retryAfter;
    private double best;

    private record Approach(Block block, org.bukkit.util.Vector direction) {}

    void openOnly(Mob mob, ScavTactics tactics) {
        clear();
        openOnRoute(mob, tactics);
    }

    private Approach openOnRoute(Mob mob, ScavTactics tactics) {
        Location here = mob.getLocation();
        var path = mob.getPathfinder().getCurrentPath();
        Location next = path == null ? null : path.getNextPoint();
        if (next == null) next = tactics.peekMoveDestination();
        if (next == null) next = tactics.directMoveDestination();
        if (next == null || next.getWorld() != here.getWorld()) return null;
        var delta = next.toVector().subtract(here.toVector()).setY(0);
        double length = delta.length();
        if (length < .01) return null;
        delta.multiply(1 / length);
        // 次の経路点が扉の直前にある場合も、進行方向のすぐ先を確認する。
        for (double d = 0; d <= Math.min(1.6, length + .55); d += .25) {
            Block block = here.clone().add(delta.clone().multiply(d)).getBlock();
            if (!(block.getBlockData() instanceof Openable open)
                    || !(open instanceof Door || open instanceof Gate)) continue;
            if (open instanceof Door door && door.getHalf() == Bisected.Half.TOP)
                block = block.getRelative(0, -1, 0);
            if (!(block.getBlockData() instanceof Openable lower)) continue;
            open = lower;
            if (!open.isOpen()) {
                open.setOpen(true);
                block.setBlockData(open);
                Sound sound = open instanceof Gate ? Sound.BLOCK_FENCE_GATE_OPEN :
                        block.getType() == org.bukkit.Material.IRON_DOOR ? Sound.BLOCK_IRON_DOOR_OPEN : Sound.BLOCK_WOODEN_DOOR_OPEN;
                block.getWorld().playSound(block.getLocation(), sound, 1, 1);
            }
            return new Approach(block, delta);
        }
        return null;
    }

    boolean move(Mob mob, ScavTactics tactics, int now) {
        Location here = mob.getLocation();
        if (entry == null) {
            if (now < retryAfter) return false;
            Approach approach = openOnRoute(mob, tactics);
            if (approach == null) return false;
            Block block = approach.block();
            if (block.getBlockData() instanceof Door door) {
                boolean alongX = door.getFacing().getModX() != 0;
                double forward = alongX ? approach.direction().getX() : approach.direction().getZ();
                if (Math.abs(forward) < .35) return false;
                var box = block.getBoundingBox();
                // 開いた板が占めている帯を除いた残りの幅の中央。
                double x = block.getX() + .5, z = block.getZ() + .5;
                if (alongX) z += freeCenterOffset(z, box.getCenterZ(), box.getWidthZ());
                else x += freeCenterOffset(x, box.getCenterX(), box.getWidthX());
                double dx = alongX ? Math.copySign(.85, forward) : 0;
                double dz = alongX ? 0 : Math.copySign(.85, forward);
                entry = new Location(here.getWorld(), x - dx, block.getY(), z - dz);
                exit = new Location(here.getWorld(), x + dx, block.getY(), z + dz);
                crossing = here.getBlockX() == block.getX() && here.getBlockZ() == block.getZ();
                retried = false;
                deadline = now + 80;
                resetProgress(now);
            }
        }
        if (entry == null) return false;
        if (entry.getWorld() != here.getWorld() || here.distanceSquared(entry) > 16 || now >= deadline)
            return finish(tactics, now);
        Location goal = crossing ? exit : entry;
        double distance = here.distance(goal);
        if (distance <= (crossing ? .30 : .10)) {
            if (crossing) return finish(tactics, now);
            crossing = true;
            goal = exit;
            resetProgress(now);
        } else if (distance < best - .06) {
            best = distance;
            lastProgress = now;
        } else if (now - lastProgress >= 15) {
            if (retried) return finish(tactics, now);
            retried = true;
            crossing = false;
            goal = entry;
            resetProgress(now);
        }
        if (tactics.walkThroughDoor(goal, !crossing)) return true;
        if (!crossing || retried) return finish(tactics, now);
        crossing = false;
        retried = true;
        resetProgress(now);
        if (tactics.walkThroughDoor(entry, true)) return true;
        return finish(tactics, now);
    }

    static double freeCenterOffset(double center, double plateCenter, double thickness) {
        return Math.copySign(thickness / 2, center - plateCenter);
    }

    void clear() { entry = exit = null; }
    private void resetProgress(int now) { best = Double.POSITIVE_INFINITY; lastProgress = now; }
    private boolean finish(ScavTactics tactics, int now) {
        clear();
        tactics.cancelDirectMove();
        retryAfter = now + 12;
        return false;
    }
}
