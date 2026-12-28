# Loomfeed

A local-first, single-device personal feed reader for subscribing to web feeds, organizing them into single-level folders, and reading articles offline.

## Core Entities

**Feed**:
订阅源。A subscribed RSS, Atom, or JSON Feed channel uniquely identified by its **Canonical Feed URL**, belonging to at most one **Folder**, and carrying a **Remote Title** with an optional user-defined **Custom Title**.
_Avoid_: Source, Channel, Subscription

**Canonical Feed URL**:
规范订阅地址。The normalized final address of a **Feed** after following permanent redirects, serving as its natural identity across manual subscriptions and **OPML Transfer**.
_Avoid_: Raw URL, Source Link

**Remote Title**:
远端标题。The title declared by a **Feed** itself and refreshed during **Sync**.
_Avoid_: Original Title, Source Name

**Custom Title**:
自定义标题。An optional user-defined display name for a **Feed** that takes precedence over **Remote Title** and is preserved across **Sync**.
_Avoid_: Alias, Nickname, Override Name

**Display Title**:
展示标题。The effective name shown for a **Feed** and written during **OPML Transfer**: **Custom Title** if set, otherwise **Remote Title**.
_Avoid_: Effective Name, Label

**Folder**:
分组。A single-level, case-insensitively uniquely named container created by the user to organize **Feeds**.
_Avoid_: Group, Category, Tag, Directory

**Unfiled**:
未分组。The virtual grouping of **Feeds** that do not belong to any **Folder**, rather than a real **Folder** entity.
_Avoid_: Default Folder, Uncategorized

**Article**:
文章。A single content unit originating from a **Feed** and stored locally for reading, uniquely identified within its **Feed** by source-provided ID, canonical article link, or content fingerprint.
_Avoid_: Entry, Item, Post, Story

**Detached Article**:
脱钩收藏文章。A **Starred** **Article** retained independently with a snapshot of its originating **Feed**'s name and **Canonical Feed URL** after that **Feed** has been unsubscribed; it re-attaches automatically if the same **Feed** is subscribed again and is removed once unstarred.
_Avoid_: Orphaned Article, Archived Article, Ghost Article

## Article Content & Timestamps

**Summary**:
摘要。A plain-text preview of an **Article** used in feed lists, taken from the source summary or extracted from its **Body**.
_Avoid_: Excerpt, Snippet, Description

**Body**:
正文。The fullest content provided by the source for an **Article**, falling back to the source summary when full content is absent.
_Avoid_: Content HTML, Full Text, Payload

**Published At**:
发布时间。The optional publication timestamp declared by the source for an **Article**.
_Avoid_: Created At, Post Date

**Fetched At**:
拉取时间。The local timestamp when Loomfeed first ingested an **Article**; serves as the comparison baseline for **Mark All as Read** cutoffs.
_Avoid_: Synced At, Inserted At, Received At

**Effective Date**:
有效时间。The timeline display and default ordering timestamp of an **Article**: **Published At** clamped not to exceed **Fetched At**, or **Fetched At** when **Published At** is absent.
_Avoid_: Sort Date, Display Time

## Reading & Curation State

**Read Status**:
阅读状态。Whether an **Article** is **Unread**（未读）or **Read**（已读）, tracked independently of **Starred**.
_Avoid_: Seen, Viewed, Opened

**Read At**:
已读时间。The local timestamp when an **Article** was most recently marked **Read** (cleared when marked **Unread**), serving as the retention cleanup baseline for read, unstarred **Articles**.
_Avoid_: Viewed At, Opened At, Last Read Time

**Starred**:
已收藏。A user-applied preservation mark on an **Article** that protects it from automatic retention cleanup and lets it survive unsubscribing as a **Detached Article**, independent of **Read Status**.
_Avoid_: Bookmarked, Favorited, Saved, Liked

**Starred At**:
收藏时间。The local timestamp when an **Article** was most recently marked **Starred** (cleared when unstarred), serving as the default reverse-chronological ordering timestamp for starred **Articles**.
_Avoid_: Saved At, Bookmarked At

**Reading Progress**:
阅读进度。A persisted reading position within an **Article**'s **Body** that allows resuming where reading left off; it is tracked independently of **Read Status** and **Starred**, and clears when returning to the top, reaching the end of the **Article**, or when **Sync** updates its **Body**.
_Avoid_: Scroll Offset, Bookmark Position, Read Percentage

**Mark All as Read**:
全部标为已读。A scoped bulk state change—across all **Feeds**, a single **Folder**, or a single **Feed**—that marks **Unread** **Articles** with **Fetched At** on or before a fixed cutoff as **Read** without altering **Starred**.
_Avoid_: Clear Unread, Dismiss All

## Ingestion, Health & Portability

**Feed Discovery**:
源自动发现。The process of probing a user-provided website or feed address to locate candidate **Feeds** for subscription.
_Avoid_: Auto-detect, Sniffing, Crawling

**Sync**:
同步。The act of fetching one or more **Feeds** from their remote addresses and merging new or updated **Articles** into local storage while preserving user state.
_Avoid_: Refresh, Fetch, Pull, Update

**Feed Status**:
源健康状态。The outcome state of a **Feed**'s latest remote **Sync**—either **Healthy**（正常）or **Failing**（失败，recording consecutive failure count and latest error summary without ever auto-unsubscribing the **Feed**); local skips caused by the device being offline do not count as failures and never transition a **Feed** to **Failing**.
_Avoid_: Sync State, Error State, Health Flag

**OPML Transfer**:
OPML 导入导出。Importing or exporting the subscription directory structure (**Folders** and **Feeds** with **Display Title**, **Canonical Feed URL**, and site URL) without transferring **Articles**, **Read Status**, or **Starred** state.
_Avoid_: Backup, Migration, Sync Export
