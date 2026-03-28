# Optional EC2 host for bank CSV uploads via SFTP (password auth + chroot layout is configured manually).
# Aligns with SftpIngestHandler: SFTP_PORT (often 2222), SFTP_BASE_DIR /upload, SFTP_PROCESSED_DIR /upload/processed.

data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]

  filter {
    name   = "name"
    values = ["al2023-ami-*-kernel-*-x86_64"]
  }

  filter {
    name   = "virtualization-type"
    values = ["hvm"]
  }
}

resource "aws_security_group" "sftp_server" {
  name        = "${var.project_name}-${var.environment}-sg-sftp-ec2"
  description = "SFTP EC2: SSH from admin CIDR; SFTP port for Lambda and external clients"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-sftp-ec2"
    Component = "sftp-ec2"
  }
}

resource "aws_vpc_security_group_ingress_rule" "ssh_admin" {
  security_group_id = aws_security_group.sftp_server.id
  description       = "SSH administration"
  ip_protocol       = "tcp"
  from_port         = 22
  to_port           = 22
  cidr_ipv4         = var.ssh_admin_cidr
}

resource "aws_vpc_security_group_ingress_rule" "sftp_public" {
  security_group_id = aws_security_group.sftp_server.id
  description       = "SFTP (Lambda has no fixed egress IP; restrict in production if possible)"
  ip_protocol       = "tcp"
  from_port         = var.sftp_port
  to_port           = var.sftp_port
  cidr_ipv4         = "0.0.0.0/0"
}

resource "aws_vpc_security_group_egress_rule" "sftp_egress_all" {
  security_group_id = aws_security_group.sftp_server.id
  description       = "Allow updates and outbound connectivity"
  ip_protocol       = "-1"
  cidr_ipv4         = "0.0.0.0/0"
}

resource "aws_eip" "sftp" {
  domain = "vpc"
  tags = {
    Name        = "${var.project_name}-${var.environment}-eip-sftp-ec2"
    Component   = "sftp-ec2"
    Environment = var.environment
    Project     = var.project_name
  }
}

resource "aws_instance" "sftp" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = var.instance_type
  subnet_id              = var.subnet_id
  vpc_security_group_ids = [aws_security_group.sftp_server.id]
  key_name               = var.key_name

  associate_public_ip_address = true

  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  root_block_device {
    volume_size           = 20
    volume_type           = "gp3"
    encrypted             = true
    delete_on_termination = true
  }

  user_data = <<-EOT
    #!/bin/bash
    set -euxo pipefail
    dnf install -y policycoreutils-python-utils
    semanage port -a -t ssh_port_t -p tcp ${var.sftp_port} 2>/dev/null || true
    printf '\nPort ${var.sftp_port}\n' > /etc/ssh/sshd_config.d/90-sftp-port.conf
    chmod 644 /etc/ssh/sshd_config.d/90-sftp-port.conf
    systemctl restart sshd
  EOT

  tags = {
    Name        = var.instance_name
    Component   = "sftp-ec2"
    Environment = var.environment
    Project     = var.project_name
    ManagedBy   = "Terraform"
    CostCenter  = var.cost_center
    CreatedDate = var.created_date
  }

  lifecycle {
    ignore_changes = [ami]
  }
}

resource "aws_eip_association" "sftp" {
  instance_id   = aws_instance.sftp.id
  allocation_id = aws_eip.sftp.id
}
