package dev.endlesshorizon.far;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLCapabilities;

/** Asks the graphics card how much memory is free. NVIDIA and AMD can answer; for others we don't know and don't limit. */
final class GraphicsMemory {
    private static final int NVIDIA_FREE_KB = 0x9049, AMD_TEXTURE_FREE_KB = 0x87FC;
    private static final int UNKNOWN = -1;
    private static int freeMb = UNKNOWN;
    /** Some drivers say they can answer and then always answer 0. Only believe one that has had room before. */
    private static boolean believable;
    private static Boolean software;

    static void check() {
        if (software == null) software = String.valueOf(GL11.glGetString(GL11.GL_RENDERER)).contains("llvmpipe");
        if (software) return; // no graphics card, it would answer with the PC's normal memory
        try {
            GLCapabilities gl = GL.getCapabilities();
            if (gl.GL_NVX_gpu_memory_info) {
                freeMb = GL11.glGetInteger(NVIDIA_FREE_KB) / 1024;
            } else if (gl.GL_ATI_meminfo) {
                int[] kb = new int[4];
                GL11.glGetIntegerv(AMD_TEXTURE_FREE_KB, kb);
                freeMb = kb[0] / 1024;
            }
            believable |= freeMb > 1000;
        } catch (RuntimeException e) {
            freeMb = UNKNOWN; // not running on OpenGL
        }
    }

    static boolean low() {
        return believable && freeMb != UNKNOWN && freeMb < 500;
    }

    static boolean plenty() {
        return !believable || freeMb == UNKNOWN || freeMb > 1200;
    }
}
