package com.watt.anim;

public enum SkillAnim {
    NONE(0),
    LEAP_LAUNCH(16),          // ย่อตัวแล้วดีดทะยานขึ้นฟ้า (Fireball Jump / Geyser / Terra Jump / Wind Launch / Sky Step)
    DIVE_HOLD(45),            // ดิ่งกลางอากาศ ง้างดาบเหนือหัวสองมือ (Meteor / Abyssal / Earthquake / Gale / Cataclysm)
    SLAM_IMPACT(18),          // ฟาดดาบทุบพื้น 4 เฟส + ย่อรับแรงกระแทก + สั่นสะเทือน (ลงพื้น Dive / ปราการศิลา / ระเบิด 8 ทิศ)
    DASH_THRUST(14),          // บิดเอวเอนตัวพุ่งทะลวง + ชี้ปลายดาบตรงไปข้างหน้า (Flame / Riptide / Tectonic / Wind / Primal Dash)
    CAST_THRUST(14),          // บิดไหล่ตวัดดาบปล่อยคลื่น/กระสุนพลังไปข้างหน้า (Solar Orb / Cyclone Bolt / Glacial Cage / Gale Slash / Counter Burst)
    EARTH_STOMP_SUMMON(18),   // ธาตุดิน: ยกดาบแล้วกระแทกปักลงพื้นอัญเชิญเขี้ยว/มาร์ก (Fangs / Ripple / Mark / Resonance Detonate)
    FIRE_SKY_CALL(20),        // ธาตุไฟ: ตวัดชูดาบขึ้นฟ้าเรียกฝนอุกกาบาต/เพลิงปะทุ (Inferno Rain / Ignite Detonate)
    WATER_GRACE_SURGE(18),    // ธาตุน้ำ: ร่ายรำเกลียววารีสองมืออย่างลื่นไหล (Maelstrom / Tidal Blast / Aqua Barrier / Cleanse)
    WIND_WHIRL_SPIN(16),      // ธาตุลม: ตวัดหมุนควงดาบสร้างพายุ (Tempest Tornado / Vacuum Lift / Wind Push)
    TELEPORT_SNAP(12),        // ผนึกแขนไขว้อกแล้วยืดออกตอนวาร์ป/พรางตัว (Swap TP / วาร์ปกลับหมุด / Mist Veil)
    TRANSFORM_ASCEND(22),     // แปลงร่างเทพธาตุ & อัลติมหาภูตพิโรธ: ย่อรวมพลัง -> ชูดาบควงขึ้นฟ้า
    DETRANSFORM_RELEASE(18);  // คืนร่าง Default: รวบแขนเข้าอก -> สะบัดแขนสลายออร่าออกด้านข้าง

    public final int defaultDurationTicks;

    SkillAnim(int defaultDurationTicks) {
        this.defaultDurationTicks = defaultDurationTicks;
    }
}
