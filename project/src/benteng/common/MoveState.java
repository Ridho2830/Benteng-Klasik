package benteng.common;

/**
 * Kondisi gerak pemain untuk sistem Sprint dan Stamina (Bagian 08.2 MVP 1.1).
 * Keadaan gerak menentukan kecepatan serta perubahan stamina pada setiap substep.
 */
public enum MoveState {
    IDLE,
    WALK,
    SPRINT
}
