# Retain Starred Articles as Detached Articles on Unsubscribe

When a user unsubscribes from a **Feed**, Loomfeed deletes all unstarred **Articles** from that feed but retains any **Starred** **Articles** as **Detached Articles** carrying a lightweight snapshot of the originating feed's **Display Title**, **Canonical Feed URL**, and site URL. We chose this over strict cascade deletion because starring in a personal local-first reader expresses explicit intent to keep a piece of reading regardless of whether the user still wants future posts from that source.

## Considered Options

- **Strict cascade delete on unsubscribe**: Simpler storage schema (non-null foreign key with cascade delete), but forces users to lose saved reading—or keep noisy feeds subscribed—whenever they prune their subscription list.
- **Soft-deleted / archived Feed records**: Keeps the foreign key intact, but leaks unsubscribed feeds into feed queries, sync scheduling, folder counts, and OPML export filters.

## Consequences

- **Article** storage must allow an absent **Feed** association alongside nullable origin snapshot metadata rather than relying purely on a non-null foreign key with cascade delete.
- Re-subscribing to the same **Canonical Feed URL** must check for matching **Detached Articles** (by origin **Canonical Feed URL** and article identity) and re-attach them to the new **Feed** instead of inserting duplicates.
- Unstarring a **Detached Article** removes its preservation status and deletes the article, since it no longer belongs to any active **Feed**.
