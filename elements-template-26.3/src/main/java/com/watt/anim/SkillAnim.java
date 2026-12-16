package com.watt.anim;

public enum SkillAnim {
    NONE(0),
    LEAP_LAUNCH(14),    // ดีดตัวขึ้นฟ้า (Fireball Jump / Geyser / Terra Jump / Wind Launch / Double Jump)
    DIVE_HOLD(45),      // ดิ่งกลางอากาศ ง้างดาบเหนือหัวสองมือ (Meteor / Abyssal / Earthquake / Gale / Cataclysm)
    SLAM_IMPACT(14),    // ฟาดดาบทุบพื้น / ปักดาบ (ลงพื้นจาก Dive / ปราการศิลา / ธาราชำระล้าง / ระเบิด 8 ทิศ)
    DASH_THRUST(12),    // พุ่งทะลวง / Air Dash (Flame / Riptide / Tectonic Ram / Wind / Primal Dash)
    SUMMON_RAISE(16),   // ชูดาบ/ตวัดแขนอัญเชิญ (เรียกเขี้ยว / ฝนอุกกาบาต / พายุน้ำวน / พายุหมุน / อัลติ / แปลงร่าง)
    CAST_THRUST(12),    // ยื่นแขน/ตวัดดาบยิงพลังไปข้างหน้า (ลูกไฟ / กระสุนลม / คุกน้ำแข็ง / คมมีดวายุ / ระเบิดสวนกลับ)
    TELEPORT_SNAP(10);  // วาร์ป / สลับตำแหน่ง (Swap TP / วาร์ปกลับหมุด)

    public final int defaultDurationTicks;

    SkillAnim(int defaultDurationTicks) {
        this.defaultDurationTicks = defaultDurationTicks;
    }
}