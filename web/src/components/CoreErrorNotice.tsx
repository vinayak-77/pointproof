import { CoreError } from "@/lib/core";

import { Notice } from "./ui";

export function CoreErrorNotice({ error }: { error: unknown }) {
  if (error instanceof CoreError) {
    return (
      <Notice tone="loss" title={error.status === 503 ? "Core API is not reachable" : error.body.error}>
        {error.body.details?.length ? <p>{error.body.details.join("; ")}</p> : null}
      </Notice>
    );
  }
  throw error;
}
