package com.gaskony.python3.gateway;

/**
 * A script request that cannot be carried out because it would collide with, or is ambiguous between, scripts that
 * already exist. REST answers 409 with the message as written.
 */
public class ScriptConflictException extends RuntimeException {
    public ScriptConflictException(String message) {
        super(message);
    }
}
