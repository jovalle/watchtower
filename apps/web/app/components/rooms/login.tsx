import { Form, useLocation } from "@remix-run/react";
import { Button } from "~/components/ui/Button";

export function ChatSignIn() {
  const { pathname } = useLocation();

  return (
    <Form
      method="post"
      action={`/auth/redirect?redirectTo=${encodeURIComponent(pathname)}`}
      reloadDocument
      className="shrink-0"
    >
      <Button type="submit" variant="secondary" size="sm">
        Sign In with Plex
      </Button>
    </Form>
  );
}
