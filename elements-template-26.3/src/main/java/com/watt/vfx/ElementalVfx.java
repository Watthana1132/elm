package com.watt.vfx;

import com.watt.transform.ElementalForm;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * ระบบตกแต่งพาร์ติเคิลและวงเวทย์เฉพาะธาตุ (Elemental VFX)
 * ออกแบบให้คมชัด สวยงาม ตรงธีมทั้ง 5 ธาตุ และประหยัด FPS แม้เปิด Shader
 */
public final class ElementalVfx {

    public enum Theme {
        FIRE(
                new DustColorTransitionOptions(0xFFE066, 0xFF3300, 1.25f),
                new DustParticleOptions(0xFF7A00, 0.95f),
                ParticleTypes.FLAME,
                ParticleTypes.SOUL_FIRE_FLAME
        ),
        WATER(
                new DustColorTransitionOptions(0x6AF6FF, 0x0052CC, 1.25f),
                new DustParticleOptions(0x38D9FF, 0.95f),
                ParticleTypes.GLOW,
                ParticleTypes.SNOWFLAKE
        ),
        EARTH(
                new DustColorTransitionOptions(0x42F584, 0xD4A237, 1.25f),
                new DustParticleOptions(0x28B85C, 0.95f),
                ParticleTypes.TOTEM_OF_UNDYING,
                ParticleTypes.HAPPY_VILLAGER
        ),
        WIND(
                new DustColorTransitionOptions(0xF0FBFF, 0x7CEBD8, 1.20f),
                new DustParticleOptions(0xB8F3FF, 0.90f),
                ParticleTypes.END_ROD,
                ParticleTypes.CLOUD
        ),
        MAHABHUTA(
                new DustColorTransitionOptions(0xFFE866, 0xFF7700, 1.35f),
                new DustParticleOptions(0xFFD94A, 1.05f),
                ParticleTypes.END_ROD,
                ParticleTypes.ELECTRIC_SPARK
        );

        public final DustColorTransitionOptions gradient;
        public final DustParticleOptions accentDust;
        public final ParticleOptions primarySpark;
        public final ParticleOptions secondarySpark;

        Theme(DustColorTransitionOptions gradient, DustParticleOptions accentDust,
              ParticleOptions primarySpark, ParticleOptions secondarySpark) {
            this.gradient = gradient;
            this.accentDust = accentDust;
            this.primarySpark = primarySpark;
            this.secondarySpark = secondarySpark;
        }

        public static Theme fromForm(ElementalForm form) {
            return switch (form) {
                case FIRE -> FIRE;
                case WATER -> WATER;
                case EARTH -> EARTH;
                case WIND -> WIND;
                case MAHABHUTA -> MAHABHUTA;
                default -> MAHABHUTA;
            };
        }
    }

    private static final DustParticleOptions[] FOUR_ELEM_DUST = new DustParticleOptions[] {
            new DustParticleOptions(0xFF4B1F, 1.15f), // ไฟ
            new DustParticleOptions(0x38E2FF, 1.15f), // น้ำ
            new DustParticleOptions(0x3FE878, 1.15f), // ดิน
            new DustParticleOptions(0xE8FAFF, 1.15f)  // ลม
    };

    private ElementalVfx() {}

    // =========================================================================
    // 1. วงเวทย์หมุนใต้เท้า + อักขระลอยรอบดาบระหว่างพนมมือบริกรรมคาถา (onUseTick)
    // =========================================================================
    public static void playChantCircle(ServerLevel level, Player player, Theme theme, int usedTicks) {
        double cx = player.getX();
        double cy = player.getY() + 0.08;
        double cz = player.getZ();
        double spin = usedTicks * 0.14;
        double radius = 1.35;

        // วงแหวนออร่าหมุนใต้เท้า (8 จุดต่อรอบ ทุก 2 ticks -> เนียนและเบาเครื่อง)
        for (int i = 0; i < 8; i++) {
            double a = spin + (Math.PI * 2.0 * i) / 8.0;
            double rx = cx + Math.cos(a) * radius;
            double rz = cz + Math.sin(a) * radius;
            ParticleOptions dust = (theme == Theme.MAHABHUTA)
                    ? FOUR_ELEM_DUST[i % 4]
                    : (i % 2 == 0 ? theme.gradient : theme.accentDust);
            level.sendParticles(dust, rx, cy, rz, 1, 0, 0, 0, 0);
        }

        // จุดยอดรูปทรงเรขาคณิตในวงเวทย์ (หมุนสวนทาง)
        int vertices = switch (theme) {
            case FIRE -> 6;
            case WATER -> 4;
            case EARTH -> 6;
            case WIND -> 3;
            case MAHABHUTA -> 4;
        };
        double innerR = 0.85;
        for (int i = 0; i < vertices; i++) {
            double a = -spin * 0.8 + (Math.PI * 2.0 * i) / vertices;
            double vx = cx + Math.cos(a) * innerR;
            double vz = cz + Math.sin(a) * innerR;
            level.sendParticles(theme.primarySpark, vx, cy + 0.05, vz, 0, 0, 0.08, 0, 0.6);
        }

        // อักขระคาถา + ประกายเล็กๆ ลอยวนรอบดาบที่ลอยอยู่หน้าอก
        if (usedTicks % 4 == 0) {
            Vec3 look = player.getLookAngle();
            Vec3 horiz = new Vec3(look.x, 0, look.z);
            horiz = horiz.lengthSqr() > 1.0E-4 ? horiz.normalize() : new Vec3(0, 0, 1);
            Vec3 swordPos = player.position().add(horiz.scale(0.55)).add(0, 1.25, 0);

            level.sendParticles(ParticleTypes.ENCHANT, swordPos.x, swordPos.y + 0.15, swordPos.z, 3, 0.35, 0.15, 0.35, 0.2);
            level.sendParticles(theme.secondarySpark, swordPos.x, swordPos.y, swordPos.z, 1, 0.28, 0.08, 0.28, 0.01);
        }
    }

    // =========================================================================
    // 2. วงแหวนดีดตัว + เกลียวพุ่งขึ้นฟ้า (Leap / Launch / Sky Step)
    // =========================================================================
    public static void playLaunchRing(ServerLevel level, Player player, Theme theme) {
        double cx = player.getX();
        double cy = player.getY() + 0.12;
        double cz = player.getZ();

        // วงคลื่นแรงดีด 2 ชั้น
        spawnRing(level, cx, cy, cz, 1.4, 24, theme.gradient, 0.08);
        spawnRing(level, cx, cy + 0.25, cz, 0.9, 14, theme.primarySpark, 0.12);

        // เกลียวคู่พุ่งส่งตัวขึ้นฟ้า
        for (int i = 0; i < 16; i++) {
            double h = i * 0.16;
            double a = i * 0.55;
            double r = 0.75 * (1.0 - i / 20.0);
            level.sendParticles(theme.accentDust, cx + Math.cos(a) * r, cy + h, cz + Math.sin(a) * r, 1, 0, 0, 0, 0);
            level.sendParticles(theme.secondarySpark, cx - Math.cos(a) * r, cy + h, cz - Math.sin(a) * r, 0, 0, 0.12, 0, 0.6);
        }
    }

    // =========================================================================
    // 3. ออร่าเริ่มดิ่งกลางอากาศ (Dive Start)
    // =========================================================================
    public static void playDiveStart(ServerLevel level, Player player, Theme theme) {
        double cx = player.getX();
        double cy = player.getY() + 1.0;
        double cz = player.getZ();
        spawnRing(level, cx, cy, cz, 1.35, 20, theme.gradient, 0.05);
        level.sendParticles(theme.primarySpark, cx, cy + 0.3, cz, 10, 0.4, 0.3, 0.4, 0.12);
    }

    // =========================================================================
    // 4. วงเวทย์กระแทกพื้น (Slam Impact / Nova / Stone Bastion)
    // =========================================================================
    public static void playSlamMandala(ServerLevel level, Vec3 pos, Theme theme, double radius) {
        double cx = pos.x, cy = pos.y + 0.12, cz = pos.z;

        // วงแหวนขอบนอก + วงแหวนชั้นใน
        spawnRing(level, cx, cy, cz, radius, 40, theme.gradient, 0.04);
        spawnRing(level, cx, cy + 0.08, cz, radius * 0.62, 26, theme.accentDust, 0.02);

        // ลวดลายเฉพาะธาตุตรงจุดกระแทก
        switch (theme) {
            case FIRE -> spawnStarPolygon(level, cx, cy + 0.1, cz, radius * 0.85, 6, 2, theme.gradient, theme.primarySpark);
            case WATER -> spawnLotusPattern(level, cx, cy + 0.1, cz, radius * 0.85, 8, theme.gradient, ParticleTypes.GLOW);
            case EARTH -> spawnPolygon(level, cx, cy + 0.1, cz, radius * 0.85, 6, theme.gradient, ParticleTypes.TOTEM_OF_UNDYING);
            case WIND -> {
                spawnTiltedRing(level, cx, cy + 0.6, cz, radius * 0.72, 24, 0.35, 0.0, theme.gradient);
                spawnTiltedRing(level, cx, cy + 0.6, cz, radius * 0.72, 24, -0.35, Math.PI * 0.5, theme.primarySpark);
            }
            case MAHABHUTA -> spawnMahabhutaMandala(level, cx, cy + 0.1, cz, radius * 0.9);
        }

        // ประกายพุ่งขึ้นฟ้าจากจุดกระแทก
        for (int i = 0; i < 16; i++) {
            double a = (Math.PI * 2.0 * i) / 16.0;
            double d = radius * 0.45;
            level.sendParticles(theme.primarySpark, cx + Math.cos(a) * d, cy + 0.15, cz + Math.sin(a) * d,
                    0, Math.cos(a) * 0.25, 0.35, Math.sin(a) * 0.25, 0.85);
        }
    }

    // =========================================================================
    // 5. โซนิกบูม + เส้นความเร็วตอนพุ่งทะลวง (Dash / Air Dash)
    // =========================================================================
    public static void playDashAfterimage(ServerLevel level, Player player, Theme theme) {
        Vec3 dir = player.getLookAngle().normalize();
        Vec3 right = dir.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() > 1.0E-4 ? right.normalize() : new Vec3(1, 0, 0);
        Vec3 up = right.cross(dir).normalize();

        Vec3 origin = player.position().add(0, 1.0, 0);

        // วงแหวนโซนิกบูมตั้งฉากกับทิศพุ่ง (2 ชั้น)
        for (int ring = 0; ring < 2; ring++) {
            Vec3 center = origin.add(dir.scale(ring * 1.1));
            double r = 0.85 + ring * 0.35;
            for (int i = 0; i < 18; i++) {
                double a = (Math.PI * 2.0 * i) / 18.0;
                Vec3 pt = center.add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
                ParticleOptions p = (ring == 0) ? theme.gradient : theme.primarySpark;
                level.sendParticles(p, pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
            }
        }

        // เส้นแสงความเร็ว 3 เส้นขนานกับทิศพุ่ง
        for (int s = 0; s < 10; s++) {
            Vec3 p = origin.add(dir.scale(s * 0.55));
            level.sendParticles(theme.accentDust, p.x, p.y, p.z, 1, 0.15, 0.15, 0.15, 0);
            if (s % 2 == 0) {
                level.sendParticles(theme.secondarySpark, p.x, p.y, p.z, 1, 0.2, 0.2, 0.2, 0.02);
            }
        }
    }

    // =========================================================================
    // 6. โค้งเสี้ยวพลังงานหน้าดาบตอนยิง/ตวัด (Cast Thrust / Counter Burst)
    // =========================================================================
    public static void playForwardArc(ServerLevel level, Player player, Theme theme) {
        Vec3 dir = player.getLookAngle().normalize();
        Vec3 right = dir.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() > 1.0E-4 ? right.normalize() : new Vec3(1, 0, 0);
        Vec3 up = right.cross(dir).normalize();

        Vec3 center = player.getEyePosition().add(dir.scale(1.25)).subtract(0, 0.2, 0);
        for (int i = -7; i <= 7; i++) {
            double angle = (i / 7.0) * (Math.PI * 0.42);
            double xOff = Math.sin(angle) * 1.35;
            double fOff = (Math.cos(angle) - 0.5) * 0.8;
            double yOff = (i / 7.0) * 0.35; // เฉียงแนวฟันสวยงาม
            Vec3 pt = center.add(right.scale(xOff)).add(dir.scale(fOff)).add(up.scale(yOff));
            level.sendParticles(theme.gradient, pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
            if (Math.abs(i) % 2 == 0) {
                level.sendParticles(theme.primarySpark, pt.x, pt.y, pt.z, 0, dir.x * 0.22, dir.y * 0.22, dir.z * 0.22, 0.7);
            }
        }
    }

    // =========================================================================
    // 7. เอกลักษณ์ธาตุดิน: วงเวทย์หกเหลี่ยมธรณี + เสาแสงมรกต (Earth Stomp Summon)
    // =========================================================================
    public static void playEarthRunicCircle(ServerLevel level, Vec3 pos, double radius) {
        double cx = pos.x, cy = pos.y + 0.1, cz = pos.z;
        spawnRing(level, cx, cy, cz, radius, 32, Theme.EARTH.gradient, 0.02);
        spawnPolygon(level, cx, cy + 0.06, cz, radius, 6, Theme.EARTH.accentDust, ParticleTypes.TOTEM_OF_UNDYING);

        // เสาแสงมรกต-ทองผุดขึ้นตรงมุมทั้ง 6 ของหกเหลี่ยม
        for (int i = 0; i < 6; i++) {
            double a = (Math.PI * 2.0 * i) / 6.0;
            double px = cx + Math.cos(a) * radius;
            double pz = cz + Math.sin(a) * radius;
            for (int h = 0; h < 5; h++) {
                level.sendParticles(Theme.EARTH.gradient, px, cy + h * 0.35, pz, 1, 0.03, 0.03, 0.03, 0);
            }
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, px, cy + 0.6, pz, 4, 0.15, 0.4, 0.15, 0.04);
        }
    }

    // =========================================================================
    // 8. เอกลักษณ์ธาตุไฟ: ดาวสุริยะ 6 แฉก + เสาเกลียวเพลิงพุ่งขึ้นฟ้า (Fire Sky Call)
    // =========================================================================
    public static void playSolarSkyPillar(ServerLevel level, Vec3 pos, double radius) {
        double cx = pos.x, cy = pos.y + 0.1, cz = pos.z;
        spawnRing(level, cx, cy, cz, radius, 32, Theme.FIRE.gradient, 0.04);
        spawnStarPolygon(level, cx, cy + 0.08, cz, radius, 6, 2, Theme.FIRE.gradient, ParticleTypes.FLAME);

        // เสาเกลียวเพลิงคู่ (ทอง-แดง + เพลิงวิญญาณ) พุ่งสู่ท้องฟ้า
        for (int i = 0; i < 24; i++) {
            double h = i * 0.25;
            double a = i * 0.45;
            double r = 0.9 + Math.sin(i * 0.25) * 0.25;
            level.sendParticles(Theme.FIRE.gradient, cx + Math.cos(a) * r, cy + h, cz + Math.sin(a) * r, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.FLAME, cx - Math.cos(a) * r, cy + h, cz - Math.sin(a) * r, 0, 0, 0.14, 0, 0.6);
            if (i % 3 == 0) {
                level.sendParticles(ParticleTypes.END_ROD, cx, cy + h, cz, 1, 0.15, 0.1, 0.15, 0.02);
            }
        }
    }

    // =========================================================================
    // 9. เอกลักษณ์ธาตุน้ำ: วงเวทย์ดอกบัววารี 8 กลีบ + ละอองเรืองแสง (Water Grace Surge)
    // =========================================================================
    public static void playWaterLotusWave(ServerLevel level, Vec3 pos, double radius) {
        double cx = pos.x, cy = pos.y + 0.12, cz = pos.z;
        spawnLotusPattern(level, cx, cy, cz, radius, 8, Theme.WATER.gradient, ParticleTypes.GLOW);
        spawnRing(level, cx, cy + 0.35, cz, radius * 0.65, 24, Theme.WATER.accentDust, 0.04);

        // อักขระมหาสมุทร (NAUTILUS) + เกล็ดหิมะลอยนุ่มนวล
        level.sendParticles(ParticleTypes.NAUTILUS, cx, cy + 1.0, cz, 16, radius * 0.45, 0.6, radius * 0.45, 0.15);
        level.sendParticles(ParticleTypes.SNOWFLAKE, cx, cy + 0.8, cz, 14, radius * 0.5, 0.5, radius * 0.5, 0.04);
    }

    // =========================================================================
    // 10. เอกลักษณ์ธาตุลม: วงแหวนพายุไขว้เอียง 2 ชั้น + เกลียวลมขาว (Wind Whirl Spin)
    // =========================================================================
    public static void playWindVortexCrown(ServerLevel level, Vec3 pos, double radius) {
        double cx = pos.x, cy = pos.y + 0.9, cz = pos.z;
        spawnTiltedRing(level, cx, cy, cz, radius, 28, 0.42, 0.0, Theme.WIND.gradient);
        spawnTiltedRing(level, cx, cy, cz, radius * 0.85, 24, -0.42, Math.PI * 0.5, Theme.WIND.accentDust);

        for (int i = 0; i < 16; i++) {
            double a = (Math.PI * 2.0 * i) / 16.0;
            level.sendParticles(ParticleTypes.END_ROD, cx + Math.cos(a) * radius * 0.6, cy + (i % 4) * 0.25,
                    cz + Math.sin(a) * radius * 0.6, 0, -Math.sin(a) * 0.22, 0.14, Math.cos(a) * 0.22, 0.8);
        }
        level.sendParticles(ParticleTypes.CRIT, cx, cy, cz, 12, radius * 0.5, 0.4, radius * 0.5, 0.18);
    }

    // =========================================================================
    // 11. วงเวทย์วาร์ป / หมอกพรางตัว (Teleport Snap)
    // =========================================================================
    public static void playTeleportSigil(ServerLevel level, Vec3 pos, Theme theme) {
        double cx = pos.x, cy = pos.y + 0.12, cz = pos.z;
        spawnRing(level, cx, cy, cz, 1.25, 22, theme.gradient, 0.02);
        spawnRing(level, cx, cy + 1.1, cz, 0.9, 16, theme.accentDust, 0.02);
        level.sendParticles(ParticleTypes.ENCHANT, cx, cy + 1.0, cz, 18, 0.45, 0.65, 0.45, 0.4);
        level.sendParticles(theme.primarySpark, cx, cy + 0.9, cz, 10, 0.35, 0.55, 0.35, 0.08);
    }

    // =========================================================================
    // 12. แปลงร่างเทพธาตุ & คืนร่าง Default (Transform / Detransform)
    // =========================================================================
    public static void playTransformMandala(ServerLevel level, Player player, Theme theme) {
        Vec3 pos = player.position();
        playSlamMandala(level, pos, theme, 2.8);

        // เสาเกลียวคู่ศักดิ์สิทธิ์พุ่งขึ้นฟ้า
        double cx = pos.x, cy = pos.y + 0.1, cz = pos.z;
        for (int i = 0; i < 26; i++) {
            double h = i * 0.16;
            double a = i * 0.48;
            double r = 1.15 * (1.0 - i / 36.0);
            ParticleOptions p1 = (theme == Theme.MAHABHUTA) ? FOUR_ELEM_DUST[i % 4] : theme.gradient;
            ParticleOptions p2 = (theme == Theme.MAHABHUTA) ? FOUR_ELEM_DUST[(i + 2) % 4] : theme.accentDust;
            level.sendParticles(p1, cx + Math.cos(a) * r, cy + h, cz + Math.sin(a) * r, 1, 0, 0, 0, 0);
            level.sendParticles(p2, cx - Math.cos(a) * r, cy + h, cz - Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
        level.sendParticles(ParticleTypes.ENCHANT, cx, cy + 1.4, cz, 24, 0.7, 0.9, 0.7, 0.5);
    }

    public static void playDetransformMist(ServerLevel level, Player player, Theme theme) {
        double cx = player.getX(), cy = player.getY() + 0.2, cz = player.getZ();
        spawnRing(level, cx, cy, cz, 1.8, 26, theme.accentDust, 0.05);
        for (int i = 0; i < 18; i++) {
            double a = (Math.PI * 2.0 * i) / 18.0;
            double h = (i / 18.0) * 1.9;
            double r = 0.7 + (i / 18.0) * 0.7;
            level.sendParticles(theme.gradient, cx + Math.cos(a) * r, cy + h, cz + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
        level.sendParticles(ParticleTypes.WHITE_ASH, cx, cy + 1.0, cz, 18, 0.6, 0.7, 0.6, 0.03);
    }

    // =========================================================================
    // Helper เรขาคณิตพาร์ติเคิล (Ring / Polygon / Star / Lotus / Tilted / Mandala)
    // =========================================================================
    private static void spawnRing(ServerLevel level, double cx, double cy, double cz,
                                  double r, int points, ParticleOptions particle, double outSpeed) {
        for (int i = 0; i < points; i++) {
            double a = (Math.PI * 2.0 * i) / points;
            double dx = Math.cos(a);
            double dz = Math.sin(a);
            if (outSpeed > 0) {
                level.sendParticles(particle, cx + dx * r, cy, cz + dz * r, 0, dx * outSpeed, 0.02, dz * outSpeed, 1.0);
            } else {
                level.sendParticles(particle, cx + dx * r, cy, cz + dz * r, 1, 0, 0, 0, 0);
            }
        }
    }

    private static void spawnPolygon(ServerLevel level, double cx, double cy, double cz,
                                     double r, int sides, ParticleOptions edgeP, ParticleOptions cornerP) {
        for (int i = 0; i < sides; i++) {
            double a1 = (Math.PI * 2.0 * i) / sides;
            double a2 = (Math.PI * 2.0 * (i + 1)) / sides;
            double x1 = cx + Math.cos(a1) * r, z1 = cz + Math.sin(a1) * r;
            double x2 = cx + Math.cos(a2) * r, z2 = cz + Math.sin(a2) * r;
            level.sendParticles(cornerP, x1, cy + 0.05, z1, 2, 0.06, 0.08, 0.06, 0.02);
            for (int s = 1; s < 5; s++) {
                double f = s / 5.0;
                level.sendParticles(edgeP, x1 + (x2 - x1) * f, cy, z1 + (z2 - z1) * f, 1, 0, 0, 0, 0);
            }
        }
    }

    private static void spawnStarPolygon(ServerLevel level, double cx, double cy, double cz,
                                         double r, int points, int step, ParticleOptions edgeP, ParticleOptions tipP) {
        for (int i = 0; i < points; i++) {
            double a1 = (Math.PI * 2.0 * i) / points;
            double a2 = (Math.PI * 2.0 * ((i + step) % points)) / points;
            double x1 = cx + Math.cos(a1) * r, z1 = cz + Math.sin(a1) * r;
            double x2 = cx + Math.cos(a2) * r, z2 = cz + Math.sin(a2) * r;
            level.sendParticles(tipP, x1, cy + 0.06, z1, 0, 0, 0.14, 0, 0.7);
            for (int s = 1; s < 6; s++) {
                double f = s / 6.0;
                level.sendParticles(edgeP, x1 + (x2 - x1) * f, cy, z1 + (z2 - z1) * f, 1, 0, 0, 0, 0);
            }
        }
    }

    private static void spawnLotusPattern(ServerLevel level, double cx, double cy, double cz,
                                          double maxR, int petals, ParticleOptions dustP, ParticleOptions glowP) {
        int samples = petals * 6;
        for (int i = 0; i < samples; i++) {
            double a = (Math.PI * 2.0 * i) / samples;
            // สมการกลีบดอกบัว: r = maxR * (0.45 + 0.55 * |cos(petals/2 * a)|)
            double r = maxR * (0.42 + 0.58 * Math.abs(Math.cos((petals * 0.5) * a)));
            double px = cx + Math.cos(a) * r;
            double pz = cz + Math.sin(a) * r;
            level.sendParticles(dustP, px, cy, pz, 1, 0, 0, 0, 0);
            if (i % 6 == 0) {
                level.sendParticles(glowP, px, cy + 0.08, pz, 2, 0.05, 0.08, 0.05, 0.02);
            }
        }
    }

    private static void spawnTiltedRing(ServerLevel level, double cx, double cy, double cz,
                                        double r, int points, double tiltX, double yaw, ParticleOptions p) {
        double cosT = Math.cos(tiltX), sinT = Math.sin(tiltX);
        double cosY = Math.cos(yaw), sinY = Math.sin(yaw);
        for (int i = 0; i < points; i++) {
            double a = (Math.PI * 2.0 * i) / points;
            double lx = Math.cos(a) * r;
            double lz = Math.sin(a) * r;
            double ly = lz * sinT;
            double tz = lz * cosT;
            double wx = lx * cosY - tz * sinY;
            double wz = lx * sinY + tz * cosY;
            level.sendParticles(p, cx + wx, cy + ly, cz + wz, 1, 0, 0, 0, 0);
        }
    }

    private static void spawnMahabhutaMandala(ServerLevel level, double cx, double cy, double cz, double r) {
        // วงแหวน 4 สีจตุธาตุ + ดาว 8 แฉกสีทองศักดิ์สิทธิ์
        for (int i = 0; i < 36; i++) {
            double a = (Math.PI * 2.0 * i) / 36.0;
            level.sendParticles(FOUR_ELEM_DUST[i % 4], cx + Math.cos(a) * r, cy, cz + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
        spawnStarPolygon(level, cx, cy + 0.08, cz, r * 0.85, 8, 3, Theme.MAHABHUTA.accentDust, ParticleTypes.END_ROD);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.5, cz, 14, r * 0.4, 0.4, r * 0.4, 0.14);
    }
}
