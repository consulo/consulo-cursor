import org.jspecify.annotations.NullMarked;

/**
 * @author VISTALL
 * @since 2026-11-13
 */
@NullMarked
module consulo.cursor {
    requires consulo.ai.api;
    requires consulo.ai.acp.api;
    requires consulo.process.api;
    requires consulo.ui.api;
    requires com.google.gson;
}
