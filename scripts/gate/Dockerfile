# The throwaway host of host.sh. herdr-core is copied in by the script; it is not in this repo.
FROM debian:trixie-slim
RUN apt-get update && apt-get install -y --no-install-recommends openssh-server iproute2 procps python3 git && mkdir -p /run/sshd && useradd -m -s /bin/bash tester && echo tester:throwaway | chpasswd
COPY herdr-core /usr/local/bin/herdr-core
RUN ln -s herdr-core /usr/local/bin/hc && chmod 755 /usr/local/bin/herdr-core
CMD ["/usr/sbin/sshd","-D"]
