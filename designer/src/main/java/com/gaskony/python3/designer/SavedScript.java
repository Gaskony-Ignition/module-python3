package com.gaskony.python3.designer;

/**
 * Represents a saved Python script with full code.
 * <p>
 * Converted to Java 17 record in v2.10.0 (eliminated 93 lines of boilerplate).
 *
 * @param id Script unique identifier
 * @param name Script display name
 * @param code Python code content
 * @param description Script description/documentation
 * @param author Script author name
 * @param createdDate Creation timestamp
 * @param lastModified Last modification timestamp
 * @param folderPath Folder path in script tree
 * @param version Script version number
 * @param pythonVersion The Python this script runs on (e.g. "3.12"); null for the gateway default
 * @param hash The gateway's version stamp of the code as loaded; sent back with a save so a change made meanwhile is refused
 *
 * @since v1.0.0 (as class)
 * @since v2.10.0 (as record)
 */
public record SavedScript(
    String id,
    String name,
    String code,
    String description,
    String author,
    String createdDate,
    String lastModified,
    String folderPath,
    String version,
    String pythonVersion,
    String hash
) {
    /** Without a version stamp (the gateway sent none). */
    public SavedScript(String id, String name, String code, String description, String author, String createdDate,
                       String lastModified, String folderPath, String version, String pythonVersion) {
        this(id, name, code, description, author, createdDate, lastModified, folderPath, version, pythonVersion, null);
    }

    /**
     * Compact constructor with validation.
     * Records automatically generate constructor, but we can add validation here.
     */
    public SavedScript {
        // Null checks for required fields
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Script name cannot be null or blank");
        }
        // Other fields can be null (optional metadata)
    }

    // Legacy getter methods for backward compatibility with existing code
    // Records generate accessor methods without "get" prefix (e.g., name() instead of getName())
    // These methods provide JavaBeans-style getters for minimal refactoring impact
    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public String getAuthor() {
        return author;
    }

    public String getCreatedDate() {
        return createdDate;
    }

    public String getLastModified() {
        return lastModified;
    }

    public String getFolderPath() {
        return folderPath;
    }

    public String getVersion() {
        return version;
    }
}
