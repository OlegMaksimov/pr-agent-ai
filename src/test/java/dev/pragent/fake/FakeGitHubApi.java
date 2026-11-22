package dev.pragent.fake;

import dev.pragent.domain.IssueComment;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.port.GitHubApi;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Потокобезопасная In-Memory Fake реализация порта {@link GitHubApi} для модульного и компонентного тестирования без сети.
 */
public class FakeGitHubApi implements GitHubApi {

    private final AtomicReference<PullRequestInfo> pullRequestInfo = new AtomicReference<>();
    private final CopyOnWriteArrayList<PullRequestFile> files = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<IssueComment> comments = new CopyOnWriteArrayList<>();
    private final AtomicLong idGenerator = new AtomicLong(1000L);
    private final AtomicReference<Supplier<? extends RuntimeException>> failureSupplier = new AtomicReference<>();

    private final AtomicInteger createCommentCallCount = new AtomicInteger(0);
    private final AtomicInteger updateCommentCallCount = new AtomicInteger(0);

    public void setPullRequestInfo(PullRequestInfo info) {
        this.pullRequestInfo.set(info);
    }

    public void setFiles(List<PullRequestFile> newFiles) {
        this.files.clear();
        this.files.addAll(newFiles);
    }

    public void addExistingComment(IssueComment comment) {
        this.comments.add(comment);
    }

    public void setFailureSupplier(Supplier<? extends RuntimeException> supplier) {
        this.failureSupplier.set(supplier);
    }

    public int getCreateCommentCallCount() {
        return createCommentCallCount.get();
    }

    public int getUpdateCommentCallCount() {
        return updateCommentCallCount.get();
    }

    public List<IssueComment> getStoredComments() {
        return List.copyOf(comments);
    }

    /**
     * Атомарно читает фабрику сбоя в локальную переменную (исключая TOCTOU race condition)
     * и выбрасывает новый экземпляр исключения, если сбой настроен.
     */
    private void throwIfFailureConfigured() {
        Supplier<? extends RuntimeException> supplier = failureSupplier.get();
        if (supplier != null) {
            throw supplier.get();
        }
    }

    @Override
    public PullRequestInfo getPullRequest(String repo, int prNumber) {
        throwIfFailureConfigured();
        return pullRequestInfo.get();
    }

    @Override
    public List<PullRequestFile> getPullRequestFiles(String repo, int prNumber) {
        throwIfFailureConfigured();
        return List.copyOf(files);
    }

    @Override
    public List<IssueComment> listIssueComments(String repo, int prNumber) {
        throwIfFailureConfigured();
        return List.copyOf(comments);
    }

    @Override
    public IssueComment createIssueComment(String repo, int prNumber, String body) {
        throwIfFailureConfigured();
        createCommentCallCount.incrementAndGet();
        IssueComment created = new IssueComment(idGenerator.incrementAndGet(), body, "ai-pr-review-bot");
        comments.add(created);
        return created;
    }

    @Override
    public synchronized IssueComment updateIssueComment(String repo, long commentId, String body) {
        throwIfFailureConfigured();
        updateCommentCallCount.incrementAndGet();
        for (int i = 0; i < comments.size(); i++) {
            IssueComment existing = comments.get(i);
            if (existing.id() == commentId) {
                IssueComment updated = new IssueComment(commentId, body, existing.author());
                comments.set(i, updated);
                return updated;
            }
        }
        throw new IllegalArgumentException("Comment not found: " + commentId);
    }
}
