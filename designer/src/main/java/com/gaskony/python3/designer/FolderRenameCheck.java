package com.gaskony.python3.designer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Renaming a folder moves its scripts one at a time. If a script would land on one that is already at the new place
 * (two folders each with an {@code __init__}, say) the rename would stop part way and leave the folder split, so the
 * clashes are found first and the whole rename is refused. Names are not case-sensitive within a folder.
 */
public final class FolderRenameCheck {
    private FolderRenameCheck() {
    }

    /** The "Folder/Name" of every script that would collide with one already there; empty means the rename is safe. */
    public static List<String> clashes(List<ScriptMetadata> all, String oldPath, String newPath) {
        List<ScriptMetadata> moving = all.stream().filter(s -> inside(s.folderPath(), oldPath)).collect(Collectors.toList());
        Set<ScriptMetadata> movingSet = Set.copyOf(moving);
        List<String> clashes = new ArrayList<>();
        for (ScriptMetadata m : moving) {
            String target = newPath + m.folderPath().substring(oldPath.length());
            for (ScriptMetadata other : all) {
                if (!movingSet.contains(other) && key(other.folderPath(), other.name()).equals(key(target, m.name()))) {
                    clashes.add(target + "/" + other.name());
                }
            }
        }
        return clashes;
    }

    private static boolean inside(String folder, String root) {
        return folder != null && (folder.equals(root) || folder.startsWith(root + "/"));
    }

    private static String key(String folder, String name) {
        return ((folder == null ? "" : folder) + "\u0000" + name).toLowerCase(Locale.ROOT);
    }
}
