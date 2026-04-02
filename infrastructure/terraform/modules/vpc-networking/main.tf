# =============================================================================
# VPC Networking Module
#
# Contains: VPC, subnets, Internet Gateway, NAT Gateways, route tables,
# and VPC endpoints (Secrets Manager, ECR DKR, ECR API, S3 Gateway).
#
# Security groups for VPC endpoints are managed in the security module.
# Interface endpoints are created WITHOUT security_group_ids here  -  the
# security module attaches SGs via aws_vpc_endpoint_security_group_association
# to break the circular dependency between vpc-networking and security modules.
# =============================================================================


# =============================================================================
# VPC and Internet Gateway
# =============================================================================

resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_hostnames = true
  enable_dns_support   = true

  tags = {
    Name = "${var.project_name}-${var.environment}-vpc"
  }
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id

  tags = {
    Name = "${var.project_name}-${var.environment}-igw"
  }
}


# =============================================================================
# Subnets
# =============================================================================

resource "aws_subnet" "public_1" {
  vpc_id                  = aws_vpc.main.id
  cidr_block              = var.public_subnet_cidrs[0] #ALB Primary Public Subnet in ap-southeast-1
  availability_zone       = var.availability_zones[0]
  map_public_ip_on_launch = true

  tags = {
    Name = "${var.project_name}-${var.environment}-public-primary"
  }
}

resource "aws_subnet" "private_app_1" {
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.private_app_subnet_cidrs[0] #Primary Private Application Subnet in ap-southeast-1
  availability_zone = var.availability_zones[0]

  tags = {
    Name = "${var.project_name}-${var.environment}-private-app-primary"
  }
}

resource "aws_subnet" "private_db_1" {
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.private_db_subnet_cidrs[0] #Primary Private Database Subnet in ap-southeast-1
  availability_zone = var.availability_zones[0]

  tags = {
    Name = "${var.project_name}-${var.environment}-private-db-primary"
  }
}

resource "aws_subnet" "public_2" {
  vpc_id                  = aws_vpc.main.id
  cidr_block              = var.public_subnet_cidrs[1] # Standby Public Subnet in ap-southeast-1b
  availability_zone       = var.availability_zones[1]
  map_public_ip_on_launch = true

  tags = {
    Name = "${var.project_name}-${var.environment}-public-standby"
  }
}

resource "aws_subnet" "private_app_2" {
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.private_app_subnet_cidrs[1] # Standby Application Subnet in ap-southeast-1b
  availability_zone = var.availability_zones[1]

  tags = {
    Name = "${var.project_name}-${var.environment}-private-app-standby"
  }
}

resource "aws_subnet" "private_db_2" {
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.private_db_subnet_cidrs[1] # Standby Database Subnet in ap-southeast-1b
  availability_zone = var.availability_zones[1]

  tags = {
    Name = "${var.project_name}-${var.environment}-private-db-standby"
  }
}


# =============================================================================
# NAT Gateways and Elastic IPs
# =============================================================================

# Elastic IPs for NAT Gateways
resource "aws_eip" "nat_primary" {
  domain = "vpc"

  tags = {
    Name = "${var.project_name}-${var.environment}-eip-nat-primary"
  }
}

resource "aws_eip" "nat_standby" {
  domain = "vpc"

  tags = {
    Name = "${var.project_name}-${var.environment}-eip-nat-standby"
  }
}

# NAT Gateways
resource "aws_nat_gateway" "primary" {
  allocation_id = aws_eip.nat_primary.id
  subnet_id     = aws_subnet.public_1.id

  tags = {
    Name = "${var.project_name}-${var.environment}-nat-primary"
  }

  depends_on = [aws_internet_gateway.main]
}

resource "aws_nat_gateway" "standby" {
  allocation_id = aws_eip.nat_standby.id
  subnet_id     = aws_subnet.public_2.id

  tags = {
    Name = "${var.project_name}-${var.environment}-nat-standby"
  }

  depends_on = [aws_internet_gateway.main]
}


# =============================================================================
# Route Tables
# =============================================================================

# Public Route Table
resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-rtb-public"
  }
}

# Private Route Tables
resource "aws_route_table" "private_primary" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.primary.id
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-rtb-private-primary"
  }
}

resource "aws_route_table" "private_standby" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.standby.id
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-rtb-private-standby"
  }
}

# Public Route Table Associations
resource "aws_route_table_association" "public_primary" {
  subnet_id      = aws_subnet.public_1.id
  route_table_id = aws_route_table.public.id
}

resource "aws_route_table_association" "public_standby" {
  subnet_id      = aws_subnet.public_2.id
  route_table_id = aws_route_table.public.id
}

# Private Route Table Associations - Primary AZ
resource "aws_route_table_association" "private_app_primary" {
  subnet_id      = aws_subnet.private_app_1.id
  route_table_id = aws_route_table.private_primary.id
}

resource "aws_route_table_association" "private_db_primary" {
  subnet_id      = aws_subnet.private_db_1.id
  route_table_id = aws_route_table.private_primary.id
}

# Private Route Table Associations - Standby AZ
resource "aws_route_table_association" "private_app_standby" {
  subnet_id      = aws_subnet.private_app_2.id
  route_table_id = aws_route_table.private_standby.id
}

resource "aws_route_table_association" "private_db_standby" {
  subnet_id      = aws_subnet.private_db_2.id
  route_table_id = aws_route_table.private_standby.id
}


# =============================================================================
# VPC Endpoints
#
# Interface endpoints (ENI, PrivateLink):
#   - secretsmanager  : ECS tasks retrieve DB credentials without internet exposure
#   - ecr.dkr         : Fargate pulls image manifests and layers from ECR
#   - ecr.api         : Fargate authenticates image pulls alongside ecr.dkr
#
# Gateway endpoint (route table entry, no ENI):
#   - s3              : ECR stores image layers in S3; required for Fargate image pulls
#
# IMPORTANT: Interface endpoints are created WITHOUT security_group_ids.
# The security module attaches SGs via aws_vpc_endpoint_security_group_association
# to avoid circular dependency (endpoints live here, SGs live in security module).
#
# Out-of-scope (routed via NAT Gateway by architecture decision):
#   - DynamoDB        : NAT path acceptable; VPC endpoint deferred
#   - SQS             : NAT path acceptable; VPC endpoint deferred
#   - CloudWatch Logs : NAT path acceptable; VPC endpoint deferred
# =============================================================================

# Secrets Manager Interface Endpoint
resource "aws_vpc_endpoint" "secretsmanager" {
  vpc_id              = aws_vpc.main.id
  service_name        = "com.amazonaws.${var.aws_region}.secretsmanager"
  vpc_endpoint_type   = "Interface"
  subnet_ids          = [aws_subnet.private_app_1.id, aws_subnet.private_app_2.id]
  private_dns_enabled = true

  tags = {
    Name      = "${var.project_name}-${var.environment}-vpce-secretsmanager"
    Component = "vpce-secretsmanager"
  }
}

# ECR DKR Interface Endpoint
resource "aws_vpc_endpoint" "ecr_dkr" {
  vpc_id              = aws_vpc.main.id
  service_name        = "com.amazonaws.${var.aws_region}.ecr.dkr"
  vpc_endpoint_type   = "Interface"
  subnet_ids          = [aws_subnet.private_app_1.id, aws_subnet.private_app_2.id]
  private_dns_enabled = true

  tags = {
    Name      = "${var.project_name}-${var.environment}-vpce-ecr-dkr"
    Component = "vpce-ecr-dkr"
  }
}

# ECR API Interface Endpoint
resource "aws_vpc_endpoint" "ecr_api" {
  vpc_id              = aws_vpc.main.id
  service_name        = "com.amazonaws.${var.aws_region}.ecr.api"
  vpc_endpoint_type   = "Interface"
  subnet_ids          = [aws_subnet.private_app_1.id, aws_subnet.private_app_2.id]
  private_dns_enabled = true

  tags = {
    Name      = "${var.project_name}-${var.environment}-vpce-ecr-api"
    Component = "vpce-ecr-api"
  }
}

# S3 Gateway Endpoint
resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.main.id
  service_name      = "com.amazonaws.${var.aws_region}.s3"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [aws_route_table.private_primary.id, aws_route_table.private_standby.id]

  tags = {
    Name      = "${var.project_name}-${var.environment}-vpce-s3"
    Component = "vpce-s3"
  }
}


# =============================================================================
# HP-01: Subnet-Level Network ACLs
#
# Three-tier NACL model replacing the default AWS allow-all NACL:
#   public       — ALB + NAT Gateway subnets (internet-facing)
#   private_app  — ECS Fargate task subnets
#   private_db   — Aurora RDS + ElastiCache Redis subnets (no internet path)
#
# NACLs are stateless: both inbound and outbound rules must explicitly allow
# the return-path ephemeral ports (1024-65535) for each flow.
# Security groups remain the primary enforcement layer; NACLs add defence-in-depth
# at the subnet boundary. Default deny (rule 32000) at the end of every NACL.
# =============================================================================

# Public tier NACL — ALB (ports 80/443 from internet) + NAT Gateway egress.
# Stateless: inbound allows user→ALB and NAT return from internet;
# outbound allows ALB→ECS forwarding (8080) and return traffic to users/internet.
resource "aws_network_acl" "public" {
  vpc_id = aws_vpc.main.id

  # ── Inbound ────────────────────────────────────────────────────────
  ingress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 443
    to_port    = 443
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  ingress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 80
    to_port    = 80
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral return from internet (NAT GW response traffic)
  ingress {
    rule_no    = 120
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral return from ECS tasks in private-app-1 to ALB
  ingress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral return from ECS tasks in private-app-2 to ALB
  ingress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  # ── Outbound ───────────────────────────────────────────────────────
  # HTTPS return to internet (CloudFront) + NAT GW outbound
  egress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 443
    to_port    = 443
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # HTTP return to internet (redirect responses)
  egress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 80
    to_port    = 80
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral return to internet (ALB→user response traffic)
  egress {
    rule_no    = 120
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # ALB forwards requests to ECS in private-app-1
  egress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # ALB forwards requests to ECS in private-app-2
  egress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # NAT GW returns responses to ECS in private-app-1 (ephemeral)
  egress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # NAT GW returns responses to ECS in private-app-2 (ephemeral)
  egress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  egress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-nacl-public"
  }
}

# Private-app tier NACL — ECS Fargate tasks.
# Inbound: ALB→ECS (8080), NAT return (internet), DB responses.
# Outbound: NAT egress (443), RDS (5432), Redis (6379), ephemeral return to ALB.
resource "aws_network_acl" "private_app" {
  vpc_id = aws_vpc.main.id

  # ── Inbound ────────────────────────────────────────────────────────
  # ALB in public-1 forwards requests to ECS
  ingress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.public_subnet_cidrs[0]
    action     = "allow"
  }
  # ALB in public-2 forwards requests to ECS
  ingress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.public_subnet_cidrs[1]
    action     = "allow"
  }
  # NAT return traffic from internet (DynamoDB, SQS, Cognito, ECR, CloudWatch)
  ingress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral returns from RDS/ElastiCache in private-db-1
  ingress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral returns from RDS/ElastiCache in private-db-2
  ingress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  # ── Outbound ───────────────────────────────────────────────────────
  # NAT egress: DynamoDB, SQS, Cognito, CloudWatch, ECR public, VPC endpoints
  egress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 443
    to_port    = 443
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # RDS PostgreSQL in private-db-1
  egress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  # RDS PostgreSQL in private-db-2
  egress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  # ElastiCache Redis in private-db-1
  egress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  # ElastiCache Redis in private-db-2
  egress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  # Ephemeral return to ALB in public-1
  egress {
    rule_no    = 400
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.public_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral return to ALB in public-2
  egress {
    rule_no    = 410
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.public_subnet_cidrs[1]
    action     = "allow"
  }
  egress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-nacl-private-app"
  }
}

# Private-db tier NACL — Aurora RDS + ElastiCache Redis.
# No internet path. Only traffic: ECS→RDS (5432), ECS→Redis (6379),
# Aurora intra-cluster replication (5432 between db subnets).
resource "aws_network_acl" "private_db" {
  vpc_id = aws_vpc.main.id

  # ── Inbound ────────────────────────────────────────────────────────
  ingress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # Aurora inter-node replication: db-1 ↔ db-2
  ingress {
    rule_no    = 120
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 130
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # Ephemeral returns for Aurora intra-cluster replication acks
  ingress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  # ── Outbound ───────────────────────────────────────────────────────
  # Ephemeral returns to ECS in private-app-1 (RDS/Redis responses)
  egress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral returns to ECS in private-app-2
  egress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # Aurora intra-cluster replication outbound db-1→db-2 and db-2→db-1
  egress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  egress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  # Ephemeral returns for Aurora replication acks outbound
  egress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  egress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  egress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-nacl-private-db"
  }
}

# Subnet associations — replace the default AWS allow-all NACL on each subnet.
# During the ~1s replacement window, the subnet falls back to the VPC default NACL
# (allow-all); security groups remain active throughout with no real exposure gap.
resource "aws_network_acl_association" "public_1" {
  subnet_id      = aws_subnet.public_1.id
  network_acl_id = aws_network_acl.public.id
}
resource "aws_network_acl_association" "public_2" {
  subnet_id      = aws_subnet.public_2.id
  network_acl_id = aws_network_acl.public.id
}
resource "aws_network_acl_association" "private_app_1" {
  subnet_id      = aws_subnet.private_app_1.id
  network_acl_id = aws_network_acl.private_app.id
}
resource "aws_network_acl_association" "private_app_2" {
  subnet_id      = aws_subnet.private_app_2.id
  network_acl_id = aws_network_acl.private_app.id
}
resource "aws_network_acl_association" "private_db_1" {
  subnet_id      = aws_subnet.private_db_1.id
  network_acl_id = aws_network_acl.private_db.id
}
resource "aws_network_acl_association" "private_db_2" {
  subnet_id      = aws_subnet.private_db_2.id
  network_acl_id = aws_network_acl.private_db.id
}
