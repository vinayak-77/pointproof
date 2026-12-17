"""Registrable domain without a public-suffix download.

Enough for the Indian and global bank hosts we fetch.
"""

# Second-level labels that sit under a two-letter country code: hdfcbank.co.in, bank.com.au.
_SECOND_LEVEL = {"co", "com", "net", "org", "gov", "ac", "edu", "nic", "firm", "gen", "ind"}


def registrable_domain(host: str) -> str:
    labels = host.lower().rstrip(".").split(".")
    if len(labels) >= 3 and len(labels[-1]) == 2 and labels[-2] in _SECOND_LEVEL:
        return ".".join(labels[-3:])
    return ".".join(labels[-2:])
