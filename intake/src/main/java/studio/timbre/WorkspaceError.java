package studio.timbre;

final class WorkspaceError extends RuntimeException {
    final int status;
    final String code;

    WorkspaceError(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static WorkspaceError bad(String message) {
        return new WorkspaceError(400, "invalid_request", message);
    }

    static WorkspaceError conflict(String code, String message) {
        return new WorkspaceError(409, code, message);
    }
}
