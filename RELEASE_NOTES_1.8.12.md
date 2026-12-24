# gubin-dpi 1.8.12

Maintenance release following 1.8.11.

- Resolve AAAA records through the selected DNS resolver when IPv6 is enabled, with A-record fallback for IPv4-only destinations.
- Preserve the selected resolver policy and avoid system DNS fallback for these lookups.
- Add unit coverage for IPv6 DNS response parsing.
